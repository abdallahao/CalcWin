package calcwin.ui.script

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import calcwin.script.ScriptFiles
import calcwin.script.ScriptSamples
import java.awt.GraphicsEnvironment
import java.nio.file.Path
import javax.swing.JOptionPane

internal enum class ScriptChoice { SAVE, DISCARD, CANCEL }

internal open class ScriptDraft {
    var code = ScriptSamples.DEFAULT_SCRIPT
    var fileName by mutableStateOf(ScriptSamples.SAMPLE_FILE_NAME)
    var currentPath: Path? = null
    var dirty by mutableStateOf(false)

    fun chooseSavePath(): Path? = ScriptFiles.saveScriptDialog(
        suggestedName = fileName.ifBlank { ScriptFiles.suggestedName() },
        initialDirectory = currentPath?.parent,
    )

    fun save(path: Path) {
        ScriptFiles.write(path, code)
        fileName = path.fileName.toString()
        currentPath = path
        dirty = false
    }

    fun confirmClose(
        ask: () -> ScriptChoice,
        choosePath: () -> Path?,
        onError: (Exception) -> Unit = {},
    ): Boolean {
        if (!dirty) return true
        return when (ask()) {
            ScriptChoice.CANCEL -> false
            ScriptChoice.DISCARD -> true
            ScriptChoice.SAVE -> {
                val path = choosePath() ?: return false
                try {
                    save(path)
                    true
                } catch (error: Exception) {
                    onError(error)
                    false
                }
            }
        }
    }
}

fun confirmScriptClose(): Boolean = ScriptDraftStore.confirmClose(
    ask = {
        if (GraphicsEnvironment.isHeadless()) ScriptChoice.CANCEL else {
            val options = arrayOf("Save", "Discard", "Cancel")
            when (JOptionPane.showOptionDialog(
                null, "Save changes to ${ScriptDraftStore.fileName}?", "Unsaved script",
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options.first(),
            )) {
                0 -> ScriptChoice.SAVE
                1 -> ScriptChoice.DISCARD
                else -> ScriptChoice.CANCEL
            }
        }
    },
    choosePath = ScriptDraftStore::chooseSavePath,
    onError = { error ->
        JOptionPane.showMessageDialog(null, error.message, "Could not save script", JOptionPane.ERROR_MESSAGE)
    },
)
