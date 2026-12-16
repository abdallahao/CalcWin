package calcwin.math

import org.matheclipse.core.interfaces.IExpr

/**
 * Symja's IAST indexing is 1-based for arguments: `get(0)` is the head, `get(1)`
 * is the first argument (see IAST.get / IExpr.first / IExpr.last). These helpers
 * expose zero-based argument access.
 */
internal fun IExpr.argAt(index: Int): IExpr = get(index + 1)

internal fun IExpr.argList(): List<IExpr> = (1..argSize()).map { get(it) }

internal fun IExpr.headName(): String = head().toString()
