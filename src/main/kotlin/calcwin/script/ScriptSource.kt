package calcwin.script

/**
 * One top-level statement extracted from a CalcWin script.
 *
 * Scripts are written in the Mathematica / Symja language. A script is split into
 * statements by [ScriptSource.split] using these rules:
 *
 *  - **Top-level newline = statement separator** (one statement per line). A newline
 *    inside `(...)`, `[...]`, `{...}`, a string or a comment does *not* split, so a
 *    multi-line definition or bracketed expression stays a single statement.
 *  - **Top-level `;` = statement separator**, and it also suppresses the result of the
 *    statement it terminates (`a = 5; a*2` prints only `10`). Semicolons nested inside
 *    brackets (for example inside `For[...]` or `Module[...]`) are *not* separators —
 *    they stay part of the statement.
 *  - `(* ... *)` comments are stripped from the statement text; nested comments are
 *    supported. Comment-only lines never produce a statement.
 *  - Strings are scanned with backslash escapes (`\"`, `\\`, …), so a `;`, newline or
 *    comment marker inside `"..."` is literal text.
 *  - Empty/whitespace/comment-only statements are ignored. A malformed script (for
 *    example an unterminated bracket) is still split as best it can and handed to
 *    Symja, which reports the syntax error.
 *
 * @property text statement source with comments stripped and surrounding whitespace
 *   trimmed; this is what is sent to the Symja evaluator.
 * @property suppressOutput true when the statement was terminated by a top-level `;`
 *   (its value is not shown in the console).
 * @property line 1-based line in the original script where the statement starts.
 * @property endLine 1-based line where the statement ended (equal to [line] for
 *   single-line statements).
 */
data class ScriptStatement(
    val text: String,
    val suppressOutput: Boolean,
    val line: Int,
    val endLine: Int = line,
)

/**
 * Splits Mathematica/Symja script text into executable statements.
 *
 * The scanner is a single pass over the source; it never reorders or rewrites
 * non-comment characters, so the concatenation of the statement texts is the original
 * script minus whitespace/comments/separators (modulo a single inserted space where a
 * comment was removed between two tokens).
 */
object ScriptSource {

    /**
     * Splits [script] into top-level statements. See [ScriptStatement] for the exact
     * rules. Never throws; malformed input yields the best-effort statement list.
     */
    fun split(script: String): List<ScriptStatement> {
        if (script.isEmpty()) return emptyList()
        val out = ArrayList<ScriptStatement>()
        val cur = StringBuilder()
        val n = script.length
        var depth = 0
        var inString = false
        var commentDepth = 0
        var line = 1
        var startLine = 1
        var hasContent = false
        var i = 0

        fun markContent() {
            if (!hasContent) {
                hasContent = true
                startLine = line
            }
        }

        fun endStatement(suppressed: Boolean) {
            val text = cur.toString().trim()
            if (text.isNotEmpty()) {
                out += ScriptStatement(
                    text = text,
                    suppressOutput = suppressed,
                    line = if (hasContent) startLine else line,
                    endLine = line,
                )
            }
            cur.clear()
            hasContent = false
        }

        while (i < n) {
            val ch = script[i]

            // ---- inside (* ... *) comment (nested): skip everything, count newlines
            if (commentDepth > 0) {
                if (ch == '(' && i + 1 < n && script[i + 1] == '*') {
                    commentDepth++
                    i += 2
                    continue
                }
                if (ch == '*' && i + 1 < n && script[i + 1] == ')') {
                    commentDepth--
                    i += 2
                    if (commentDepth == 0 && cur.isNotEmpty() && !cur.last().isWhitespace()) {
                        // Removing a comment must not glue two tokens together: 1+(*c*)2 -> 1+ 2.
                        cur.append(' ')
                    }
                    continue
                }
                if (ch == '\n') {
                    line++
                } else if (ch == '\r') {
                    if (i + 1 < n && script[i + 1] == '\n') i++ // CRLF counts as one newline
                    line++
                }
                i++
                continue
            }

            // ---- inside "..." string literal
            if (inString) {
                cur.append(ch)
                if (ch == '\\') {
                    // Backslash escapes the next character (including a quote or newline).
                    if (i + 1 < n) {
                        val next = script[i + 1]
                        if (next == '\r' && i + 2 < n && script[i + 2] == '\n') {
                            cur.append("\r\n")
                            line++
                            i += 3
                            continue
                        }
                        cur.append(next)
                        if (next == '\n') line++
                        else if (next == '\r') line++
                        i += 2
                        continue
                    }
                    i++
                    continue
                }
                if (ch == '"') inString = false
                if (ch == '\n') line++
                else if (ch == '\r' && (i + 1 >= n || script[i + 1] != '\n')) line++
                i++
                continue
            }

            // ---- normal code
            when {
                ch == '"' -> {
                    markContent()
                    inString = true
                    cur.append(ch)
                    i++
                }

                ch == '(' && i + 1 < n && script[i + 1] == '*' -> {
                    // Comment starts; its text is stripped. A separator space is appended
                    // when the comment closes if needed.
                    commentDepth = 1
                    i += 2
                }

                ch == '(' || ch == '[' || ch == '{' -> {
                    markContent()
                    depth++
                    cur.append(ch)
                    i++
                }

                ch == ')' || ch == ']' || ch == '}' -> {
                    markContent()
                    if (depth > 0) depth--
                    cur.append(ch)
                    i++
                }

                ch == ';' && depth == 0 -> {
                    endStatement(suppressed = true)
                    i++
                }

                ch == '\n' || ch == '\r' -> {
                    val isCrLf = ch == '\r' && i + 1 < n && script[i + 1] == '\n'
                    if (depth == 0) {
                        endStatement(suppressed = false)
                    } else {
                        cur.append('\n')
                    }
                    line++
                    i += if (isCrLf) 2 else 1
                }

                ch.isWhitespace() -> {
                    // Leading whitespace of a statement is dropped; inner whitespace is kept.
                    if (cur.isNotEmpty()) cur.append(ch)
                    i++
                }

                else -> {
                    markContent()
                    cur.append(ch)
                    i++
                }
            }
        }
        endStatement(suppressed = false)
        return out
    }

    /** Convenience: the statement texts only (see [split] for the full metadata). */
    fun splitText(script: String): List<String> = split(script).map { it.text }
}
