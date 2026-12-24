package com.lirix.app.translations

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Only this adapter knows ML Kit. SDK tasks can outlive coroutine cancellation. */
internal class MlKitTranslationBackend : OnDeviceTranslator {
    private val manager get() = RemoteModelManager.getInstance()

    /** ML Kit reports no progress. */
    override val downloadProgress: StateFlow<MachineDownloadProgress?>? = null

    override fun version(source: String, target: String): String? {
        // The models write simplified characters only, yet read both kinds.
        if (target == "zh-Hant") return null
        val from = code(source) ?: return null
        val to = code(target) ?: return null
        return "mlkit-translate-17.0.3/lines-v2:$from-$to".takeIf { from != to }
    }

    override suspend fun missingBytes(source: String, target: String): Long =
        missing(source, target).size * MODEL_BYTES

    override suspend fun download(source: String, target: String, allowMetered: Boolean) {
        val conditions = DownloadConditions.Builder().apply { if (!allowMetered) requireWifi() }.build()
        for (language in missing(source, target)) {
            currentCoroutineContext().ensureActive()
            manager.download(TranslateRemoteModel.Builder(language).build(), conditions).awaitResult()
        }
    }

    override suspend fun translate(lines: List<String>, source: String, target: String): List<String?> {
        val client = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(code(source)!!).setTargetLanguage(code(target)!!).build())
        var pending: Task<String>? = null
        val repeated = mutableMapOf<String, String>()
        return try {
            lines.map { line ->
                currentCoroutineContext().ensureActive()
                repeated.getOrPut(line) { client.translate(line).also { pending = it }.awaitResult() }.ifBlank { null }
            }
        } finally {
            val task = pending
            if (task == null || task.isComplete) client.close() else task.addOnCompleteListener { client.close() }
        }
    }

    override suspend fun storedBytes(): Long = (installed() - TranslateLanguage.ENGLISH).size * MODEL_BYTES

    override suspend fun clear() {
        for (language in installed() - TranslateLanguage.ENGLISH) manager.deleteDownloadedModel(TranslateRemoteModel.Builder(language).build()).awaitResult()
    }

    private suspend fun installed(): Set<String> =
        manager.getDownloadedModels(TranslateRemoteModel::class.java).awaitResult().map { it.language }.toSet()

    private suspend fun missing(source: String, target: String): Set<String> =
        setOf(code(source)!!, code(target)!!) - TranslateLanguage.ENGLISH - installed()

    private fun code(language: String): String? = TranslateLanguage.fromLanguageTag(when (language) {
        "nb" -> "no"
        "zh-Hant" -> "zh"
        else -> language
    })

    private companion object { const val MODEL_BYTES = 30_000_000L }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
    addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}
