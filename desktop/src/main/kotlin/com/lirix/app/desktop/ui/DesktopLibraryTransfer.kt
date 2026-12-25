package com.lirix.app.desktop.ui

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import com.lirix.app.desktop.library.DesktopLibraryRepository
import com.lirix.app.desktop.system.DesktopFiles
import com.lirix.app.platform.logError
import com.lirix.app.transfer.LibraryFiles
import com.lirix.app.transfer.LibraryTransfer
import com.lirix.app.ui.components.LibraryTransferSheet
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Settings → «Перенос библиотеки» on the computer. */
@Composable
internal fun DesktopLibraryTransferSection(repository: DesktopLibraryRepository) {
    val colors = LirixThemeTokens.colors
    var open by remember { mutableStateOf(false) }
    Text(LirixStrings.message("Перенос библиотеки"), color = colors.textPrimary, fontSize = 22.sp)
    Text(LirixStrings.message("Сохранить библиотеку в файл или дополнить её из файла с другого устройства"), color = colors.textSecondary)
    OutlinedButton(onClick = { open = true }) { Text(LirixStrings.message("Открыть перенос")) }
    if (open) DesktopLibraryTransferDialog(repository) { open = false }
}

@Composable
private fun DesktopLibraryTransferDialog(repository: DesktopLibraryRepository, onDismiss: () -> Unit) {
    val transfer = remember(repository) {
        LibraryTransfer(repository.transferable, LibraryFiles.COMPUTER, onError = { logError("LibraryTransfer", "Library transfer failed", it) })
    }
    val scope = rememberCoroutineScope()
    val step by transfer.step.collectAsState()
    LaunchedEffect(transfer) { transfer.refresh() }
    suspend fun choose(save: Boolean): File? = withContext(Dispatchers.IO) {
        DesktopFiles.choose(LirixStrings.message(if (save) "Сохранить в файл" else "Загрузить из файла"), LibraryFiles.EXTENSION, save, LibraryFiles.fileName())
    }
    LibraryTransferSheet(
        step = step,
        onSave = { scope.launch { choose(save = true)?.let { file -> transfer.save(file.name) { replacing(file) } } } },
        onShare = null,
        onOpen = { scope.launch { choose(save = false)?.let { file -> transfer.open { file.inputStream() } } } },
        onTakeFileTexts = transfer::takeFileTexts,
        onAdd = { scope.launch { transfer.add() } },
        onRestart = { scope.launch { transfer.restart() } },
        onDismiss = onDismiss
    )
}

/** An earlier copy with this name is replaced only when the new one is completely on the disk. */
internal fun replacing(file: File): java.io.OutputStream {
    val part = File(file.absoluteFile.parentFile, "${file.name}.part")
    return object : java.io.FilterOutputStream(part.outputStream()) {
        private var failed = false
        override fun write(b: ByteArray, off: Int, len: Int) = try { out.write(b, off, len) } catch (e: java.io.IOException) { failed = true; throw e }
        override fun close() {
            out.close()
            if (failed) part.delete() else Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
