package com.lirix.app.ui.hub

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.rules.HubIndex
import com.lirix.app.rules.HubResult
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.TeachAutoRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

sealed interface HubCatalog {
    data object Loading : HubCatalog
    data class Failed(val error: HubError) : HubCatalog
    data class Ready(val index: HubIndex) : HubCatalog
}

sealed interface HubEvent {
    data class Activated(val name: String) : HubEvent
    data class Failed(val name: String) : HubEvent
    /** Not one library song was found; the screen asks whether to switch it on anyway. */
    data class NothingFound(val entry: HubEntry, val draftSaved: Boolean) : HubEvent
    data class ChangedByUser(val name: String) : HubEvent
    data class Refused(val name: String, val error: HubError) : HubEvent
    data class UpdatedStaysOff(val name: String) : HubEvent
}

/**
 * State of the rules hub screen. The catalogue is fetched only by [load], which the screen calls
 * when it opens (decision D2); installing sends at most three song names to the rule's own site.
 */
class RulesHubViewModel(
    private val db: AppDatabase,
    private val client: RulesHubClient,
    private val run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome
) : ViewModel() {
    private val _catalog = MutableStateFlow<HubCatalog>(HubCatalog.Loading)
    val catalog: StateFlow<HubCatalog> = _catalog

    /** Stored rules by id, to show each entry's install state. */
    val installed: StateFlow<Map<String, CustomLyricsRuleEntity>> = db.lyricsDao().observeAllRules()
        .map { rules -> rules.associateBy { it.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy

    private val _events = MutableSharedFlow<HubEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<HubEvent> = _events

    private var started = false

    fun loadOnce() { if (!started) load() }

    fun load() {
        started = true
        _catalog.value = HubCatalog.Loading
        viewModelScope.launch {
            _catalog.value = when (val r = client.loadIndex()) {
                is HubResult.Ok -> HubCatalog.Ready(r.value)
                is HubResult.Failed -> HubCatalog.Failed(r.error)
            }
        }
    }

    fun install(entry: HubEntry) {
        if (entry.hubId in _busy.value) return
        _busy.update { it + entry.hubId }
        viewModelScope.launch {
            try {
                val library = withContext(Dispatchers.IO) { db.musicDao().getRecentTracks(PROBE_LIBRARY_SIZE) }
                val blacklist = withContext(Dispatchers.IO) { runCatching { db.blacklistDao().getActiveRules() }.getOrDefault(emptyList()) }
                val probes = TeachAutoRule.pickProbes(null, "", library, cyrillic = "ru" in entry.language, blacklist = blacklist)
                val result = withContext(Dispatchers.IO) {
                    RulesHubInstaller.install(db, entry, probes, load = { client.loadRule(it) }, run = run)
                }
                _events.emit(
                    when (result) {
                        is HubInstallResult.Activated -> HubEvent.Activated(entry.name)
                        is HubInstallResult.NotActivated -> if (result.check == HubCheck.NothingFound) {
                            HubEvent.NothingFound(entry, result.draftSaved)
                        } else HubEvent.Failed(entry.name)
                        is HubInstallResult.Refused -> HubEvent.Refused(entry.name, result.error)
                        HubInstallResult.ChangedByUser -> HubEvent.ChangedByUser(entry.name)
                        is HubInstallResult.UpdatedStaysOff -> HubEvent.UpdatedStaysOff(entry.name)
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Rules hub: install failed")
                _events.emit(HubEvent.Failed(entry.name))
            } finally {
                _busy.update { it - entry.hubId }
            }
        }
    }

    /** The user's explicit "switch on anyway" for a fresh draft that found no library song. */
    fun activateAnyway(entry: HubEntry) {
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) { RulesHubInstaller.activateDraft(db, RulesHubInstaller.ruleId(entry.hubId)) }
            if (done) _events.emit(HubEvent.Activated(entry.name))
        }
    }

    companion object {
        private const val PROBE_LIBRARY_SIZE = 300

        fun provideFactory(context: Context, db: AppDatabase, appVersionCode: Int): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = RulesHubViewModel(
                db,
                RulesHubClient(
                    com.lirix.app.feature.lyrics.HubHttpTransport(),
                    RulesHubClient.pinnedKeys(),
                    appVersionCode,
                    watermarkStore = RulesHubWatermarkStore(context)
                ),
                run = { rule, track -> CustomRuleLyricsProvider(rule).resolve(track, allowDraft = true) }
            ) as T
        }
    }
}
