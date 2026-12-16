package calces.math

import calces.input.BinaryOp
import calces.input.MathNode
import org.matheclipse.core.eval.EvalEngine
import org.matheclipse.core.eval.exception.AbortException
import org.matheclipse.core.eval.exception.IterationLimitExceeded
import org.matheclipse.core.eval.exception.RecursionLimitExceeded
import org.matheclipse.core.eval.exception.TimeoutException
import org.matheclipse.core.interfaces.IExpr
import org.matheclipse.parser.client.SyntaxError
import org.slf4j.LoggerFactory
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException as FutureTimeoutException
import java.util.concurrent.atomic.AtomicInteger

/** Raised when the Symja engine cannot be initialized (missing definitions or failed smoke check). */
class EngineInitException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Single-threaded Symja worker with cancellation and timeout.
 *
 * Design:
 *  - all Symja work runs on one dedicated daemon thread (Symja EvalEngine is not
 *    thread-safe); callers may call [evaluate] concurrently and are serialized.
 *  - recursion limit 512, iteration limit 100000, default timeout 60 s.
 *  - the custom definitions resource (symja_custom_definitions.txt) is
 *    registered at startup; a smoke check verifies `SinDegree[30] == 1/2`.
 *  - on timeout/cancellation the worker session is discarded and a fresh one
 *    is started for the next evaluation (Symja interrupt checks abort long
 *    loops; `Pause` also returns on interrupt).
 *  - `Ans` / `PreAns` are kept as evaluated Symja input expressions and
 *    substituted by [AstLowering] on the next evaluation.
 */
class SymjaEngine(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val definitionResources: List<String> = DEFAULT_DEFINITION_RESOURCES,
) : AutoCloseable {

    data class InitReport(
        val definitionsTotal: Int,
        val definitionsFailed: Int,
        val failedDefinitionPreviews: List<String>,
        val smokePassed: Boolean,
        val initDurationMs: Long,
    )

    /** Result of a raw (unformatted) evaluation, used by Details/Statistics services. */
    data class RawOutcome(
        val ok: Boolean,
        val expr: IExpr? = null,
        val error: String? = null,
        val timedOut: Boolean = false,
    )

    /** Result of a raw evaluation with Symja's `Print[...]` output captured. */
    data class CapturedOutcome(
        val ok: Boolean,
        val expr: IExpr? = null,
        val error: String? = null,
        val stdout: String = "",
        val timedOut: Boolean = false,
        val cancelled: Boolean = false,
    )

    private data class Session(
        val id: Int,
        val executor: ExecutorService,
    ) {
        @Volatile
        var engine: EvalEngine? = null

        @Volatile
        var healthy: Boolean = true
    }

    private sealed interface WorkerResult<out T> {
        data class Ok<T>(val value: T) : WorkerResult<T>
        data class Failed(
            val message: String,
            val timedOut: Boolean = false,
            val cancelled: Boolean = false,
        ) : WorkerResult<Nothing>
    }

    private val lock = Any()
    private val sessionIds = AtomicInteger(0)
    private var session: Session? = null
    private var closed = false

    @Volatile
    private var activeFuture: Future<*>? = null

    @Volatile
    private var activeSession: Session? = null

    @Volatile
    private var cancelFlag: Boolean = false

    /** Last evaluated result and the one before it, as Symja input expressions. */
    private var lastResultExpr: String? = null
    private var preLastResultExpr: String? = null

    /** Registered user-function definitions (re-applied to every fresh worker session). */
    @Volatile
    private var userDefinitions: List<String> = emptyList()

    private val log = LoggerFactory.getLogger(SymjaEngine::class.java)

    @Volatile
    var initReport: InitReport? = null
        private set

    @Volatile
    var initialized: Boolean = false
        private set

    private val definitionStatements: List<String> by lazy { loadDefinitionStatements() }

    // ------------------------------------------------------------ lifecycle

    /** Initializes the worker, registers definitions and runs the smoke check. Idempotent. */
    fun initialize(): InitReport {
        synchronized(lock) {
            check(!closed) { "SymjaEngine is closed" }
            if (initialized && session?.healthy == true) {
                return initReport!!
            }
            startSessionLocked()
            return initReport!!
        }
    }

    /** Clears Ans/PreAns (used by tests and a future "clear memory" command). */
    fun resetAns() {
        synchronized(lock) {
            lastResultExpr = null
            preLastResultExpr = null
        }
    }

    val ansExpression: String?
        get() = synchronized(lock) { lastResultExpr }

    val preAnsExpression: String?
        get() = synchronized(lock) { preLastResultExpr }

    /**
     * Cancels the currently running evaluation. The caller of [evaluate] /
     * [evaluateSymja] returns promptly with `cancelled = true`; the old worker
     * session is discarded.
     */
    fun cancelCurrent() {
        cancelFlag = true
        activeSession?.let { it.healthy = false }
        activeFuture?.cancel(true)
    }

    /**
     * Drops the current worker session so the next evaluation starts from a fresh
     * Symja engine. Used after statistics batches: heavy `N[...]`/`$data` work can
     * leave Symja's internal numeric state such that a later `N[Sqrt[2]]` hits the
     * iteration limit. Definitions, user functions and Ans/PreAns are re-applied on
     * the next session; the cost is one ~100–250 ms warm re-initialization.
     */
    fun resetSession() {
        synchronized(lock) {
            session?.let { invalidateLocked(it) }
        }
    }

    override fun close() {
        val toClose: Session?
        synchronized(lock) {
            closed = true
            toClose = session
            session = null
            initialized = false
        }
        toClose?.let {
            it.healthy = false
            it.executor.shutdownNow()
        }
    }

    // ------------------------------------------------------------ public API

    /**
     * Evaluates [ast] with the given [config]. Never throws for user errors.
     * @param variables Symja input for named symbols (MatA, VecA, table variable, constants).
     * @param timeoutMsOverride test/diagnostic hook; null uses the engine timeout (60 s).
     */
    fun evaluate(
        ast: MathNode,
        config: EvalConfig,
        variables: Map<String, String> = emptyMap(),
        timeoutMsOverride: Long? = null,
    ): EvalOutcome {
        synchronized(lock) {
            if (closed) return EvalOutcome.failure("Engine is closed")
            // Fresh request: clear any stale cancel request; a cancel arriving from here on
            // (including during session init or before the worker future is registered) is
            // remembered via cancelFlag and honoured by runOnWorker.
            cancelFlag = false
            val timeout = timeoutMsOverride ?: timeoutMs
            return try {
                evalLocked(ast, config, variables, timeout)
            } catch (e: EngineInitException) {
                EvalOutcome.failure("Engine initialization failed: ${e.message}")
            } catch (t: Throwable) {
                log.warn("Unexpected evaluation failure", t)
                EvalOutcome.failure(friendlyError(t))
            }
        }
    }

    /**
     * Raw Symja evaluation returning the IExpr (no formatting, no Ans update).
     * Used by DetailsEngine, StatService and user-function validation.
     */
    fun evaluateRaw(rawExpr: String, timeoutMsOverride: Long? = null): RawOutcome {
        synchronized(lock) {
            if (closed) return RawOutcome(false, error = "Engine is closed")
            cancelFlag = false
            val timeout = timeoutMsOverride ?: timeoutMs
            return try {
                val s = ensureSessionLocked()
                when (val r = evalOn(s, rawExpr, timeout)) {
                    is WorkerResult.Ok -> RawOutcome(true, expr = r.value)
                    is WorkerResult.Failed -> RawOutcome(false, error = r.message, timedOut = r.timedOut)
                }
            } catch (e: EngineInitException) {
                RawOutcome(false, error = "Engine initialization failed: ${e.message}")
            } catch (t: Throwable) {
                log.warn("Unexpected raw evaluation failure", t)
                RawOutcome(false, error = friendlyError(t))
            }
        }
    }

    /**
     * Raw evaluation with Symja's `Print[...]` stream captured. Used by the script
     * runner: statements execute one at a time, their printed output and final
     * expression are collected for the console, and `iterationLimit` can be lowered
     * per run (recursion limit remains 512; timeout/cancellation semantics match
     * [evaluateRaw]). The engine's stream and limits are restored afterwards.
     */
    fun evaluateCapture(
        rawExpr: String,
        timeoutMsOverride: Long? = null,
        iterationLimit: Int? = null,
    ): CapturedOutcome {
        synchronized(lock) {
            if (closed) return CapturedOutcome(false, error = "Engine is closed")
            cancelFlag = false
            val timeout = timeoutMsOverride ?: timeoutMs
            return try {
                val s = ensureSessionLocked()
                val engine = s.engine!!
                val oldOut = engine.outPrintStream
                val oldIteration = engine.iterationLimit
                val buffer = java.io.ByteArrayOutputStream()
                val capture = java.io.PrintStream(buffer, true, "UTF-8")
                engine.setOutPrintStream(capture)
                if (iterationLimit != null) {
                    engine.setIterationLimit(iterationLimit.coerceIn(1_000, 1_000_000))
                }
                val result = try {
                    runOnWorker(s, timeout, "capture") { engine.evaluate(rawExpr) }
                } finally {
                    runCatching { capture.flush() }
                    runCatching { engine.setOutPrintStream(oldOut) }
                    runCatching { engine.setIterationLimit(oldIteration) }
                }
                val printed = buffer.toString("UTF-8").trimEnd()
                when (result) {
                    is WorkerResult.Ok -> CapturedOutcome(true, expr = result.value, stdout = printed)
                    is WorkerResult.Failed -> CapturedOutcome(
                        ok = false,
                        error = result.message,
                        stdout = printed,
                        timedOut = result.timedOut,
                        cancelled = result.cancelled,
                    )
                }
            } catch (e: EngineInitException) {
                CapturedOutcome(false, error = "Engine initialization failed: ${e.message}")
            } catch (t: Throwable) {
                log.warn("Unexpected captured evaluation failure", t)
                CapturedOutcome(false, error = friendlyError(t))
            }
        }
    }

    /**
     * Replaces the set of user-function definitions. Definitions are registered
     * on the current worker session (if any) and re-registered on every fresh
     * session after a timeout/cancellation.
     */
    fun setUserDefinitions(definitions: List<String>) {
        synchronized(lock) {
            cancelFlag = false
            userDefinitions = definitions
            val s = session
            if (initialized && s != null && s.healthy) {
                for (def in definitions) {
                    when (val r = evalOn(s, def, timeoutMs)) {
                        is WorkerResult.Failed -> log.warn("User function registration failed ({}): {}", preview(def), r.message)
                        else -> Unit
                    }
                }
            }
        }
    }

    /** Registers one user function (e.g. from the Functions dialog) on the live session. */
    fun registerUserFunction(definition: String): EvalOutcome {
        synchronized(lock) {
            cancelFlag = false
            val fnName = definition.substringBefore('[').trim()
            userDefinitions = userDefinitions.filterNot { it.substringBefore('[').trim() == fnName } + definition
            if (closed) return EvalOutcome.failure("Engine is closed")
            return try {
                val s = ensureSessionLocked()
                when (val r = evalOn(s, definition, timeoutMs)) {
                    is WorkerResult.Ok -> EvalOutcome.success(FormattedResult("", ""))
                    is WorkerResult.Failed -> EvalOutcome.failure(r.message, r.timedOut, r.cancelled)
                }
            } catch (e: EngineInitException) {
                EvalOutcome.failure("Engine initialization failed: ${e.message}")
            }
        }
    }

    /** Removes a user function from the live session (`Clear[name]`) and from the persisted set. */
    fun unregisterUserFunction(name: String): EvalOutcome {
        synchronized(lock) {
            cancelFlag = false
            userDefinitions = userDefinitions.filterNot { it.trimStart().startsWith("$name[") || it.trimStart().startsWith("$name [") }
            if (closed || !initialized || session?.healthy != true) return EvalOutcome.success(FormattedResult("", ""))
            return try {
                val s = ensureSessionLocked()
                when (val r = evalOn(s, "Clear[$name]", timeoutMs)) {
                    is WorkerResult.Ok -> EvalOutcome.success(FormattedResult("", ""))
                    is WorkerResult.Failed -> EvalOutcome.failure(r.message, r.timedOut, r.cancelled)
                }
            } catch (e: EngineInitException) {
                EvalOutcome.failure("Engine initialization failed: ${e.message}")
            }
        }
    }

    /**
     * Evaluates a raw Symja expression (diagnostics and tests only; not used by
     * the UI). Applies N[...] in DECIMAL mode and formats NORMAL.
     */
    fun evaluateSymja(rawExpr: String, config: EvalConfig = EvalConfig(), timeoutMsOverride: Long? = null): EvalOutcome {
        synchronized(lock) {
            if (closed) return EvalOutcome.failure("Engine is closed")
            cancelFlag = false
            val timeout = timeoutMsOverride ?: timeoutMs
            return try {
                val s = ensureSessionLocked()
                val useN = config.calcType == CalcType.DECIMAL
                val expr = if (useN) "N[($rawExpr)]" else rawExpr
                when (val r = evalOn(s, expr, timeout)) {
                    is WorkerResult.Ok -> EvalOutcome.success(ResultFormatter.normal(r.value, config))
                    is WorkerResult.Failed -> EvalOutcome.failure(r.message, r.timedOut, r.cancelled)
                }
            } catch (e: EngineInitException) {
                EvalOutcome.failure("Engine initialization failed: ${e.message}")
            } catch (t: Throwable) {
                log.warn("Unexpected raw evaluation failure", t)
                EvalOutcome.failure(friendlyError(t))
            }
        }
    }

    // ------------------------------------------------------------ core pipeline

    private fun evalLocked(
        ast: MathNode,
        config: EvalConfig,
        variables: Map<String, String>,
        timeoutMs: Long,
    ): EvalOutcome {
        val s = ensureSessionLocked()
        val ans = lastResultExpr
        val preAns = preLastResultExpr

        val divMod = divModOperands(ast, config)
        if (divMod != null) {
            return evalDivModLocked(s, divMod, config, variables, timeoutMs, ans, preAns)
        }

        val symjaExpr = try {
            AstLowering.lower(ast, config, ans, preAns, variables)
        } catch (e: IllegalArgumentException) {
            return EvalOutcome.failure(e.message ?: "Invalid expression")
        }

        val applyN = config.calcType == CalcType.DECIMAL &&
            (config.outputFormat == OutputFormat.NORMAL || config.outputFormat == OutputFormat.COMPLEX ||
                config.outputFormat == OutputFormat.POLAR_COORDINATES) && config.baseN == null
        val evalExpr = if (applyN) "N[$symjaExpr]" else symjaExpr

        val base = when (val r = evalOn(s, evalExpr, timeoutMs)) {
            is WorkerResult.Ok -> r.value
            is WorkerResult.Failed -> return EvalOutcome.failure(r.message, r.timedOut, r.cancelled)
        }

        // Symja leaves Inverse[...] unevaluated for singular matrices. Surface a clear
        // error instead of returning the unevaluated expression as if it were a result.
        if (base.isAST() && base.head().toString() == "Inverse" && base.argSize() >= 1) {
            val matrixArg = SymjaInputPrinter.print(base.argAt(0))
            when (val det = evalOn(s, "Det[($matrixArg)]", timeoutMs)) {
                is WorkerResult.Ok -> {
                    if (det.value.isZero() || det.value.toString() == "0") {
                        return EvalOutcome.failure("Matrix is singular: inverse does not exist")
                    }
                }
                is WorkerResult.Failed -> Unit
            }
        }

        // BASE-N mode: integer results are shown in the selected base, masked to the bit width.
        val baseN = config.baseN
        if (baseN != null && config.outputFormat == OutputFormat.NORMAL && base.isInteger()) {
            val n = runCatching { java.math.BigInteger(base.toString()) }.getOrNull()
            if (n != null) {
                val text = BaseNFormatter.format(n, baseN)
                rememberResult(base)
                return EvalOutcome.success(FormattedResult(text, BaseNFormatter.latex(text), base.toString()))
            }
        }

        val formatted = when (config.outputFormat) {
            OutputFormat.NORMAL, OutputFormat.COMPLEX -> ResultFormatter.normal(base, config)
            OutputFormat.POLAR_COORDINATES -> formatPolarLocked(s, base, config, timeoutMs)
                ?: return polarFallbackOrFailure(s, base, config)
            OutputFormat.DMS -> ResultFormatter.dms(base)
            OutputFormat.MIXED_FRACTION -> ResultFormatter.mixedFraction(base, config.calcType)
            OutputFormat.PERCENT -> ResultFormatter.percent(base)
            OutputFormat.FACTOR_INTEGER -> formatFactorsLocked(s, base, config, timeoutMs)
                ?: return EvalOutcome.failure("Prime factorization timed out")
            OutputFormat.DIV_MOD -> ResultFormatter.normal(base, config)
        }
        rememberResult(base)
        return EvalOutcome.success(formatted)
    }

    private fun formatPolarLocked(s: Session, base: IExpr, config: EvalConfig, timeoutMs: Long): FormattedResult? {
        val baseInput = SymjaInputPrinter.print(base)
        // In DECIMAL mode, force numeric modulus and argument explicitly. Symja's N
        // may keep exact complex constants (e.g. N[1+I] stays 1+I), so N[Abs[...]]
        // / N[Arg...[...]] guarantees a numeric polar result.
        val numeric = config.calcType == CalcType.DECIMAL
        val modExpr = if (numeric) "N[Abs[$baseInput]]" else "Abs[$baseInput]"
        val argFunc = AngleFunctionMap.argFunction(config.angleMode)
        val argExpr = if (numeric) "N[$argFunc[$baseInput]]" else "$argFunc[$baseInput]"
        val mod = evalOn(s, modExpr, timeoutMs)
        val arg = evalOn(s, argExpr, timeoutMs)
        if (mod is WorkerResult.Ok && arg is WorkerResult.Ok) {
            return ResultFormatter.polar(mod.value, arg.value, config.angleMode)
        }
        return null
    }

    private fun polarFallbackOrFailure(s: Session, base: IExpr, config: EvalConfig): EvalOutcome {
        // If a helper evaluation failed without timing out, show the normal result.
        if (s.healthy) return EvalOutcome.failure("Could not convert the result to polar coordinates")
        return EvalOutcome.failure("Evaluation timed out while converting to polar coordinates", timedOut = true)
    }

    private fun formatFactorsLocked(s: Session, base: IExpr, config: EvalConfig, timeoutMs: Long): FormattedResult? {
        if (!base.isInteger()) return ResultFormatter.normal(base, config)
        if (base.isZero() || base.isOne() || base.toString() == "-1") {
            return ResultFormatter.primeFactors(base, base)
        }
        val absInput = SymjaInputPrinter.print(base).let { if (it.startsWith("-")) "($it)" else it }
        return when (val r = evalOn(s, "FactorInteger[Abs[$absInput]]", timeoutMs)) {
            is WorkerResult.Ok -> ResultFormatter.primeFactors(base, r.value)
            is WorkerResult.Failed -> null
        }
    }

    private fun evalDivModLocked(
        s: Session,
        operands: Pair<MathNode, MathNode>,
        config: EvalConfig,
        variables: Map<String, String>,
        timeoutMs: Long,
        ans: String?,
        preAns: String?,
    ): EvalOutcome {
        val left = try {
            AstLowering.lower(operands.first, config, ans, preAns, variables)
        } catch (e: IllegalArgumentException) {
            return EvalOutcome.failure(e.message ?: "Invalid expression")
        }
        val right = try {
            AstLowering.lower(operands.second, config, ans, preAns, variables)
        } catch (e: IllegalArgumentException) {
            return EvalOutcome.failure(e.message ?: "Invalid expression")
        }
        val q = when (val r = evalOn(s, "Quotient[$left, $right]", timeoutMs)) {
            is WorkerResult.Ok -> r.value
            is WorkerResult.Failed -> return EvalOutcome.failure(r.message, r.timedOut, r.cancelled)
        }
        val rem = when (val r = evalOn(s, "Mod[$left, $right]", timeoutMs)) {
            is WorkerResult.Ok -> r.value
            is WorkerResult.Failed -> return EvalOutcome.failure(r.message, r.timedOut, r.cancelled)
        }
        // Remember the quotient as Ans (and keep the old Ans as PreAns).
        rememberResult(q)
        return EvalOutcome.success(ResultFormatter.divMod(q, rem))
    }

    private fun divModOperands(ast: MathNode, config: EvalConfig): Pair<MathNode, MathNode>? = when {
        ast is MathNode.Binary && ast.op == BinaryOp.DIVMOD -> ast.left to ast.right
        config.outputFormat == OutputFormat.DIV_MOD && ast is MathNode.Binary && ast.op == BinaryOp.DIV ->
            ast.left to ast.right
        else -> null
    }

    private fun rememberResult(expr: IExpr) {
        val text = expr.toString()
        if (text.startsWith("\$")) return // $Aborted / $Failed are not useful Ans values
        val input = SymjaInputPrinter.print(expr)
        if (input.length > 100_000) return
        preLastResultExpr = lastResultExpr
        lastResultExpr = input
    }

    // ------------------------------------------------------------ worker plumbing

    private fun ensureSessionLocked(): Session {
        val current = session
        if (current != null && current.healthy) return current
        if (current != null) {
            current.healthy = false
            current.executor.shutdownNow()
            session = null
        }
        return startSessionLocked()
    }

    private fun startSessionLocked(): Session {
        val s = Session(sessionIds.incrementAndGet(), Executors.newSingleThreadExecutor { r ->
            Thread(r, "symja-eval-${sessionIds.get()}").apply { isDaemon = true }
        })
        val future = s.executor.submit(Callable { initSession(s) })
        val report = try {
            future.get(INIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            s.healthy = false
            s.executor.shutdownNow()
            val cause = when (e) {
                is ExecutionException -> e.cause ?: e
                else -> e
            }
            throw EngineInitException("Failed to initialize Symja engine: ${friendlyError(cause)}", cause)
        }
        session = s
        initReport = report
        initialized = true
        return s
    }

    /** Runs on the dedicated worker thread. */
    private fun initSession(s: Session): InitReport {
        val started = System.nanoTime()
        val engine = EvalEngine(true)
        engine.setRecursionLimit(RECURSION_LIMIT)
        engine.setIterationLimit(ITERATION_LIMIT)
        s.engine = engine

        val statements = definitionStatements
        val failures = ArrayList<String>()
        for (statement in statements) {
            try {
                engine.evaluate(statement)
            } catch (t: Throwable) {
                failures += preview(statement)
                log.warn("Custom Symja definition failed: {} -> {}", preview(statement), friendlyError(t))
            }
        }

        // User-defined functions (persisted in user_functions) are re-registered on every session.
        for (definition in userDefinitions) {
            try {
                engine.evaluate(definition)
            } catch (t: Throwable) {
                log.warn("User function registration failed: {} -> {}", preview(definition), friendlyError(t))
            }
        }

        // Smoke check required by the pre-build spec: SinDegree[30] == 1/2.
        var smoke = smokeCheck(engine)
        if (!smoke) {
            // Re-register all definitions once (e.g. if a dependency was defined later) and re-check.
            for (statement in statements) {
                runCatching { engine.evaluate(statement) }
            }
            smoke = smokeCheck(engine)
        }
        if (!smoke) {
            s.healthy = false
            throw EngineInitException(
                "Symja smoke check failed: SinDegree[30] did not evaluate to 1/2 " +
                    "(definitions: ${statements.size}, failed: ${failures.size})",
            )
        }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        log.info(
            "Symja engine initialized in {} ms: {} definitions ({} failed), smoke check passed",
            elapsed, statements.size, failures.size,
        )
        return InitReport(statements.size, failures.size, failures.take(5), true, elapsed)
    }

    private fun smokeCheck(engine: EvalEngine): Boolean {
        return try {
            val diff = engine.evaluate("SinDegree[30] - 1/2")
            val value = engine.evaluate("SinDegree[30]")
            val grad = engine.evaluate("SinGradian[100/3] - 1/2")
            (diff.isZero || diff.toString() == "0") &&
                (value.toString() == "1/2" || diff.isZero) &&
                (grad.isZero || grad.toString() == "0")
        } catch (t: Throwable) {
            log.warn("Smoke check threw: {}", friendlyError(t))
            false
        }
    }

    private fun evalOn(s: Session, symjaExpr: String, timeoutMs: Long): WorkerResult<IExpr> =
        runOnWorker(s, timeoutMs, "eval") { s.engine!!.evaluate(symjaExpr) }

    private fun <T> runOnWorker(s: Session, timeoutMs: Long, label: String, task: () -> T): WorkerResult<T> {
        val future = s.executor.submit(Callable { task() })
        activeFuture = future
        activeSession = s
        // A cancel that landed while the session was starting/before the future was
        // published must win over the evaluation: honour it immediately.
        if (cancelFlag) {
            future.cancel(true)
            invalidateLocked(s)
            if (activeFuture === future) activeFuture = null
            if (activeSession === s) activeSession = null
            return WorkerResult.Failed("Evaluation cancelled", cancelled = true)
        }
        try {
            val value = future.get(timeoutMs, TimeUnit.MILLISECONDS)
            return WorkerResult.Ok(value)
        } catch (e: FutureTimeoutException) {
            val wasCancelled = cancelFlag
            future.cancel(true)
            invalidateLocked(s)
            return if (wasCancelled) {
                WorkerResult.Failed("Evaluation cancelled", cancelled = true)
            } else {
                WorkerResult.Failed("Evaluation timed out after ${timeoutMs} ms", timedOut = true)
            }
        } catch (e: CancellationException) {
            invalidateLocked(s)
            return WorkerResult.Failed("Evaluation cancelled", cancelled = true)
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            if (cancelFlag || cause is TimeoutException || cause is InterruptedException || cause is CancellationException) {
                invalidateLocked(s)
                return if (cancelFlag) {
                    WorkerResult.Failed("Evaluation cancelled", cancelled = true)
                } else {
                    WorkerResult.Failed("Evaluation timed out", timedOut = true)
                }
            }
            val message = friendlyError(cause)
            // Symja's iteration/recursion abort paths can leave numeric/thread-local state in a
            // condition where later evaluations spuriously hit the iteration limit. Drop the
            // worker session so the next evaluation starts clean (same recovery as timeouts).
            val sessionPoisoned = cause is Error ||
                message.contains("Iteration limit", ignoreCase = true) ||
                message.contains("Recursion limit", ignoreCase = true) ||
                message.contains("stack overflow", ignoreCase = true)
            if (sessionPoisoned) invalidateLocked(s)
            return WorkerResult.Failed(message)
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            invalidateLocked(s)
            return WorkerResult.Failed("Evaluation cancelled", cancelled = true)
        } finally {
            if (activeFuture === future) activeFuture = null
            if (activeSession === s) activeSession = null
        }
    }

    private fun invalidateLocked(s: Session) {
        s.healthy = false
        if (session === s) session = null
        s.executor.shutdownNow()
    }

    // ------------------------------------------------------------ definitions / errors

    private fun loadDefinitionStatements(): List<String> {
        val out = ArrayList<String>()
        for (resource in definitionResources) {
            val stream = javaClass.getResourceAsStream(resource)
                ?: throw EngineInitException("Missing classpath resource $resource")
            val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
            out += splitStatements(text)
        }
        return out
    }

    private fun preview(statement: String): String {
        val first = statement.lineSequence().firstOrNull()?.trim().orEmpty()
        return if (first.length > 100) first.take(100) + "…" else first
    }

    private fun friendlyError(t: Throwable): String {
        val raw = when (t) {
            is TimeoutException -> "Evaluation timed out"
            is RecursionLimitExceeded -> "Recursion limit exceeded ($RECURSION_LIMIT)"
            is StackOverflowError -> "Recursion limit exceeded (stack overflow)"
            is IterationLimitExceeded -> "Iteration limit exceeded ($ITERATION_LIMIT)"
            is OutOfMemoryError -> "Memory limit exceeded"
            is AbortException -> "Evaluation aborted"
            is SyntaxError -> "Syntax error: ${t.message.orEmpty()}"
            else -> t.message ?: t.javaClass.simpleName
        }
        val line = raw.lineSequence().firstOrNull()?.trim().orEmpty()
        return if (line.length > 300) line.take(300) + "…" else line.ifEmpty { t.javaClass.simpleName }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 60_000L
        const val RECURSION_LIMIT: Int = 512
        const val ITERATION_LIMIT: Int = 100_000
        private const val INIT_TIMEOUT_MS: Long = 120_000L

        /** Base definitions + statistical regression helpers (CalcLinearRegression/CalcQuadraticRegression/…). */
        val DEFAULT_DEFINITION_RESOURCES: List<String> = listOf(
            "/symja_custom_definitions.txt",
            "/symja_stats_definitions.txt",
        )

        /** Splits the Mathematica-style definitions file at top-level semicolons. */
        fun splitStatements(text: String): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var depth = 0
            var inString = false
            var i = 0
            while (i < text.length) {
                val ch = text[i]
                if (inString) {
                    cur.append(ch)
                    if (ch == '"' && text.getOrNull(i - 1) != '\\') inString = false
                } else {
                    when (ch) {
                        '"' -> {
                            inString = true
                            cur.append(ch)
                        }
                        '(', '[', '{' -> {
                            depth++
                            cur.append(ch)
                        }
                        ')', ']', '}' -> {
                            depth--
                            cur.append(ch)
                        }
                        ';' -> if (depth == 0) {
                            val s = cur.toString().trim()
                            if (s.isNotEmpty()) out += s
                            cur.clear()
                        } else {
                            cur.append(ch)
                        }
                        else -> cur.append(ch)
                    }
                }
                i++
            }
            val tail = cur.toString().trim()
            if (tail.isNotEmpty()) out += tail
            return out
        }
    }
}
