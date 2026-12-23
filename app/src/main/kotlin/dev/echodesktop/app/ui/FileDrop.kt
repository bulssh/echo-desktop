package dev.echodesktop.app.ui

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import org.slf4j.LoggerFactory
import java.awt.datatransfer.DataFlavor
import java.io.File

/** Files dropped from the explorer: music plays, extensions are offered for installation. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.acceptFiles(onFiles: (List<File>) -> Unit): Modifier {
    val latest by rememberUpdatedState(onFiles)
    val target = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = runCatching {
                    (event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>()
                }.onFailure { LoggerFactory.getLogger("dev.echodesktop.app.ui.FileDrop").warn("Dropped files cannot be read", it) }
                    .getOrDefault(emptyList())
                if (files.isNotEmpty()) latest(files)
                return files.isNotEmpty()
            }
        }
    }
    return dragAndDropTarget({ it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }, target)
}
