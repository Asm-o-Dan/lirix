package com.lirix.app.transfer

import com.lirix.app.storage.LibraryArchive
import com.lirix.app.storage.LibraryArchives
import com.lirix.app.storage.LibraryMergePlan
import com.lirix.app.storage.LibrarySnapshot
import com.lirix.app.transfer.LibraryTransferStep.Work
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The library of this device. Both calls wait for the recorder of listening history and keep it waiting. */
interface TransferableLibrary {
    suspend fun read(): LibrarySnapshot
    suspend fun add(incoming: LibrarySnapshot, takeFileTexts: Boolean): LibraryMergePlan
}

/** Saving the library to a file and adding a file to the library: the same steps on the phone and on the computer. */
class LibraryTransfer(
    private val library: TransferableLibrary,
    private val origin: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onError: (Throwable) -> Unit = {}
) {
    private val mutableStep = MutableStateFlow<LibraryTransferStep>(LibraryTransferStep.Start())
    val step: StateFlow<LibraryTransferStep> = mutableStep.asStateFlow()
    private var opened: LibraryArchive? = null

    /** Back to the first page. Whatever was read from a file is forgotten; nothing was written yet. */
    suspend fun restart(saved: String? = null, problem: LibraryTransferProblem? = null) {
        opened = null
        mutableStep.value = LibraryTransferStep.Start(saved = saved, problem = problem)
        val summary = attempt { LibrarySummary.of(library.read()) }.getOrNull()
        mutableStep.compareAndSet(LibraryTransferStep.Start(saved = saved, problem = problem), LibraryTransferStep.Start(summary, saved, problem))
    }

    /** The page is shown (again): the counts are read anew, a message or an opened file stays. */
    suspend fun refresh() {
        (mutableStep.value as? LibraryTransferStep.Start)?.let { restart(it.saved, it.problem) }
    }

    /** The page is closed. Work in progress is not touched. */
    fun forget() {
        if (mutableStep.value is LibraryTransferStep.Working) return
        opened = null
        mutableStep.value = LibraryTransferStep.Start()
    }

    suspend fun unavailable() = restart(problem = LibraryTransferProblem.UNAVAILABLE)

    /** Writes the library to [open]; [name] is shown when it worked. The file is touched only after everything is ready. */
    suspend fun save(name: String?, open: () -> OutputStream?): Boolean {
        if (!begin(Work.SAVING)) return false
        val packed = attempt {
            val library = library.read()
            ByteArrayOutputStream().also { LibraryFiles.write(library, origin, it) }
        }.getOrElse { restart(problem = problemOf(it, LibraryTransferProblem.LIBRARY)); return false }
        val written = attempt { (open() ?: throw IOException("No access to the file")).use { packed.writeTo(it) } }
        restart(name.takeIf { written.isSuccess }, written.exceptionOrNull()?.let { LibraryTransferProblem.UNAVAILABLE })
        return written.isSuccess
    }

    /** Reads a file and shows what it would change. */
    suspend fun open(open: () -> InputStream?) {
        if (!begin(Work.READING)) return
        attempt {
            val archive = (open() ?: throw IOException("No access to the file")).use { LibraryFiles.read(it) }
            archive to LibraryArchives.plan(library.read(), archive.data)
        }.onSuccess { (archive, plan) ->
            opened = archive
            val fromPhone = when (archive.origin) { LibraryFiles.PHONE -> true; LibraryFiles.COMPUTER -> false; else -> null }
            mutableStep.value = LibraryTransferStep.Preview(fromPhone, archive.exportedAt, LibraryChanges.of(plan))
        }.onFailure { restart(problem = problemOf(it, LibraryTransferProblem.UNAVAILABLE)) }
    }

    fun takeFileTexts(take: Boolean) {
        (mutableStep.value as? LibraryTransferStep.Preview)?.let { mutableStep.value = it.copy(takeFileTexts = take) }
    }

    /** Adds the opened file. Leaving the screen does not stop it halfway. */
    suspend fun add() {
        val preview = mutableStep.value as? LibraryTransferStep.Preview ?: return
        val archive = opened ?: return
        mutableStep.value = LibraryTransferStep.Working(Work.ADDING)
        withContext(NonCancellable) {
            attempt { library.add(archive.data, preview.takeFileTexts) }
                .onSuccess { opened = null; mutableStep.value = LibraryTransferStep.Done(LibraryChanges.of(it)) }
                .onFailure { restart(problem = problemOf(it, LibraryTransferProblem.LIBRARY)) }
        }
    }

    private fun begin(work: Work): Boolean {
        if (mutableStep.value is LibraryTransferStep.Working) return false
        mutableStep.value = LibraryTransferStep.Working(work)
        return true
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = withContext(io) {
        try { Result.success(block()) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { onError(e); Result.failure(e) }
        catch (e: OutOfMemoryError) { onError(e); Result.failure(LibraryFileException(LibraryTransferProblem.TOO_LARGE, e)) }
    }

    private fun problemOf(error: Throwable, otherwise: LibraryTransferProblem) = (error as? LibraryFileException)?.problem ?: otherwise
}
