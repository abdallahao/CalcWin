package calcwin.ui.graph

import calcwin.data.GraphWorkspacesRepository
import calcwin.graph.GraphWorkspace

/** Keep the current draft across panel disposal. Serialize writes with delete/reset and close. */
internal class GraphEdits(private val repo: GraphWorkspacesRepository?) {
    @Volatile
    var pending: GraphWorkspace? = null
        private set

    @Synchronized
    fun record(workspace: GraphWorkspace) {
        if (repo != null && workspace.id != null) pending = workspace
    }

    @Synchronized
    fun flush(): Boolean {
        val draft = pending ?: return true
        return discardAfter {
            repo!!.save(draft)
            true
        }
    }

    @Synchronized
    fun discardAfter(action: () -> Boolean): Boolean {
        if (!runCatching(action).getOrDefault(false)) return false
        pending = null
        return true
    }
}
