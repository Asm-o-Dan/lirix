package com.lirix.app.translations

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class MachineDownloadProgress(val received: Long, val total: Long)

data class MachineTranslationRequest(
    val title: String, val artist: String, val original: String, val targetLanguage: String,
    /** Chosen by the user for this song; null leaves it to be detected. */
    val sourceLanguage: String? = null
)

sealed interface MachineTranslationResult {
    data class Translated(val document: SongTranslation, val sourceLanguage: String?) : MachineTranslationResult
    /** The language is not on the device yet and the network is metered: the user decides. */
    data class DownloadNeeded(val sourceLanguage: String, val bytes: Long) : MachineTranslationResult
    /** Only the online service can do it, and the user has not allowed sending the words yet. */
    data class OnlineConsentNeeded(val sourceLanguage: String?) : MachineTranslationResult
    data class Unsupported(val sourceLanguage: String) : MachineTranslationResult
    data object SameLanguage : MachineTranslationResult
    data object UnknownLanguage : MachineTranslationResult
    data object NoConnection : MachineTranslationResult
    data object NoSpace : MachineTranslationResult
}

/** Texts a third-party engine obliges the app to show. Null when nothing is required. */
data class MachineTranslationNotice(val text: String, val links: List<Pair<String, String>>)

/** Optional platform capability; results never enter the published/manual translation DAO. */
interface MachineTranslationFallback {
    val enabled: StateFlow<Boolean>
    fun setEnabled(value: Boolean)
    suspend fun translate(request: MachineTranslationRequest, allowDownload: Boolean = false): MachineTranslationResult

    val downloadProgress: StateFlow<MachineDownloadProgress?>? get() = null
    val notice: MachineTranslationNotice? get() = null

    /** Null when this build has no online service. */
    val onlineAllowed: StateFlow<Boolean>? get() = null
    fun setOnlineAllowed(value: Boolean) = Unit

    /** Track key to the language chosen by the user. */
    val sourceLanguages: StateFlow<Map<String, String>> get() = NoSourceLanguages
    fun setSourceLanguage(trackKey: String, language: String?) = Unit
    fun languageName(language: String): String = TranslationLanguages.labels[language] ?: language

    suspend fun storedBytes(): Long = 0
    suspend fun clearStorage() = Unit
}

private val NoSourceLanguages: StateFlow<Map<String, String>> = MutableStateFlow(emptyMap())

/** A person's translation always wins; possible matches are replaced only when the user asks. */
internal fun machineFallbackAllowed(
    state: AutomaticTranslationState?, enabled: Boolean, hasHumanDocument: Boolean,
    hasPreview: Boolean, insteadOfCandidates: Boolean = false
): Boolean = enabled && !hasHumanDocument && !hasPreview && when (state) {
    AutomaticTranslationState.Missing, is AutomaticTranslationState.Failed -> true
    is AutomaticTranslationState.Candidates -> insteadOfCandidates
    else -> false
}

/** Runs the fallback while it is allowed and forgets the result as soon as the request changes. */
@Stable
class MachineTranslationState internal constructor() {
    var result by mutableStateOf<MachineTranslationResult?>(null)
        internal set
    var busy by mutableStateOf(false)
        internal set
    var failed by mutableStateOf(false)
        internal set
    internal var attempt by mutableIntStateOf(0)
    internal var downloadRequested = false
    internal var run = 0

    val document: SongTranslation? get() = (result as? MachineTranslationResult.Translated)?.document

    /** The language found for the song, once known. */
    val sourceLanguage: String? get() = when (val known = result) {
        is MachineTranslationResult.Translated -> known.sourceLanguage
        is MachineTranslationResult.DownloadNeeded -> known.sourceLanguage
        is MachineTranslationResult.OnlineConsentNeeded -> known.sourceLanguage
        is MachineTranslationResult.Unsupported -> known.sourceLanguage
        else -> null
    }

    /** Nothing happens until the user answers a question. */
    val needsReader: Boolean get() = result is MachineTranslationResult.DownloadNeeded || result is MachineTranslationResult.OnlineConsentNeeded

    fun retry(download: Boolean = false) {
        downloadRequested = download
        attempt++
    }
}

@Composable
fun rememberMachineTranslation(fallback: MachineTranslationFallback?, request: MachineTranslationRequest, allowed: Boolean): MachineTranslationState {
    val state = remember(fallback, request) { MachineTranslationState() }
    LaunchedEffect(state, allowed, state.attempt) {
        state.result = null
        state.failed = false
        if (!allowed || fallback == null) {
            state.busy = false
            return@LaunchedEffect
        }
        // An abandoned attempt may end after the next one has begun: it must not speak for it.
        val run = ++state.run
        state.busy = true
        val download = state.downloadRequested
        state.downloadRequested = false
        try {
            val result = fallback.translate(request, download)
            currentCoroutineContext().ensureActive()
            state.result = result
        } catch (_: TimeoutCancellationException) { state.failed = true }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            state.failed = true
        } finally { if (state.run == run) state.busy = false }
    }
    return state
}

/** The automatic translation for a view without controls of its own, such as the karaoke. */
@Composable
fun rememberQuietMachineTranslation(
    fallback: MachineTranslationFallback, automatic: AutomaticSongTranslations, trackKey: String,
    title: String, artist: String, original: String, hasHumanDocument: Boolean, visible: Boolean
): MachineTranslationState {
    val language by automatic.language.collectAsState()
    val states by automatic.states.collectAsState()
    val enabled by fallback.enabled.collectAsState()
    val sources by fallback.sourceLanguages.collectAsState()
    val request = remember(title, artist, original, language, sources[trackKey]) {
        MachineTranslationRequest(title, artist, original, language, sources[trackKey])
    }
    val allowed = visible && title.isNotBlank() && original.isNotBlank() &&
        machineFallbackAllowed(states[automatic.stateKey(trackKey, language)], enabled, hasHumanDocument, hasPreview = false)
    return rememberMachineTranslation(fallback, request, allowed)
}
