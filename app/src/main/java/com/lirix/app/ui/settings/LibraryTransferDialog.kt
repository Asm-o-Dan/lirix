package com.lirix.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lirix.app.R
import com.lirix.app.feature.MonotonicSessionRecorder
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LibraryArchives
import com.lirix.app.storage.LibraryMergePlan
import com.lirix.app.storage.LibrarySnapshot
import com.lirix.app.transfer.LibraryFiles
import com.lirix.app.transfer.LibraryTransfer
import com.lirix.app.transfer.TransferableLibrary
import com.lirix.app.ui.components.LibraryTransferSheet
import com.lirix.app.ui.i18n.findHostActivity
import com.lirix.app.ui.library.LibraryExclusions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File

/** The library of this phone: the database and the songs taken out of the library list. */
internal class PhoneLibrary(private val db: AppDatabase, private val exclusions: LibraryExclusions) : TransferableLibrary {
    override suspend fun read(): LibrarySnapshot =
        LibraryArchives.snapshot(db).copy(hiddenTracks = exclusions.removed.value.toList())

    override suspend fun add(incoming: LibrarySnapshot, takeFileTexts: Boolean): LibraryMergePlan {
        val plan = MonotonicSessionRecorder.forDao(db.musicDao()).pausedFor(db.musicDao()) { LibraryArchives.merge(db, incoming, takeFileTexts) }
        // Not worth failing a finished merge: at worst a removed song is visible again.
        if (!exclusions.removeAll(plan.data.hiddenTracks)) Timber.w("Removed songs of the file were not hidden")
        return plan
    }
}

/** Outlives a turned screen: a file being read or added is not started over. */
internal class LibraryTransferViewModel(library: TransferableLibrary, private val resolver: ContentResolver, cacheDir: File) : ViewModel() {
    private val transfer = LibraryTransfer(library, LibraryFiles.PHONE, onError = { Timber.w(it, "Library transfer failed") })
    val step = transfer.step
    private val folder = File(cacheDir, "library")
    private val mutableReady = MutableStateFlow<File?>(null)
    /** A file to hand to the system share sheet, once. */
    val ready: StateFlow<File?> = mutableReady.asStateFlow()

    fun show() { viewModelScope.launch { transfer.refresh() } }
    fun restart() { viewModelScope.launch { transfer.restart() } }
    fun dismiss() = transfer.forget()
    fun unavailable() { viewModelScope.launch { transfer.unavailable() } }
    fun save(uri: Uri) { viewModelScope.launch { transfer.save(displayName(uri)) { resolver.openOutputStream(uri, "wt") } } }
    fun open(uri: Uri) { viewModelScope.launch { transfer.open { resolver.openInputStream(uri) } } }
    fun takeFileTexts(take: Boolean) = transfer.takeFileTexts(take)
    fun add() { viewModelScope.launch { transfer.add() } }

    fun prepareToShare() {
        viewModelScope.launch {
            val file = File(folder, LibraryFiles.fileName())
            val written = transfer.save(name = null) {
                // Copies of earlier shares are of no use to anybody.
                folder.listFiles()?.forEach { it.delete() }
                folder.mkdirs()
                file.outputStream()
            }
            if (written) mutableReady.value = file
        }
    }
    fun shared() { mutableReady.value = null }

    private fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: LibraryFiles.fileName()

    companion object {
        fun factory(context: Context) = viewModelFactory {
            val app = context.applicationContext
            initializer { LibraryTransferViewModel(PhoneLibrary(AppDatabase.getInstance(app), LibraryExclusions.get(app)), app.contentResolver, app.cacheDir) }
        }
    }
}

/** Settings → «Перенос библиотеки» on the phone: the system pickers and the share sheet around the common page. */
@Composable
fun LibraryTransferDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val owner = context.findHostActivity() as ViewModelStoreOwner
    val viewModel = remember(owner) { ViewModelProvider(owner, LibraryTransferViewModel.factory(context))[LibraryTransferViewModel::class.java] }
    val step by viewModel.step.collectAsState()
    val ready by viewModel.ready.collectAsState()
    val chooserTitle = stringResource(R.string.transfer_title)
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LibraryFiles.MIME)) { it?.let(viewModel::save) }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(viewModel::open) }
    fun pick(launch: () -> Unit) = try { launch() } catch (_: ActivityNotFoundException) { viewModel.unavailable() }
    LaunchedEffect(viewModel) { viewModel.show() }
    LaunchedEffect(ready) {
        ready?.let { file ->
            viewModel.shared()
            pick { context.startActivity(shareIntent(context, file, chooserTitle)) }
        }
    }
    LibraryTransferSheet(
        step = step,
        onSave = { pick { saver.launch(LibraryFiles.fileName()) } },
        onShare = viewModel::prepareToShare,
        // The file has no registered type: every program names it differently.
        onOpen = { pick { opener.launch(arrayOf("*/*")) } },
        onTakeFileTexts = viewModel::takeFileTexts,
        onAdd = viewModel::add,
        onRestart = viewModel::restart,
        onDismiss = { viewModel.dismiss(); onDismiss() }
    )
}

private fun shareIntent(context: Context, file: File, title: String): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).setType(LibraryFiles.MIME).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(file.name, uri)
    return Intent.createChooser(send, title)
}
