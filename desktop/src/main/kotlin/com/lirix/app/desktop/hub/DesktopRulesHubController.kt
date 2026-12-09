package com.lirix.app.desktop.hub

import com.lirix.app.feature.lyrics.HubHttpTransport
import com.lirix.app.feature.lyrics.HubRuleCheck
import com.lirix.app.feature.lyrics.HubRuleInstallResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.RuleHttpClient
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.feature.lyrics.SharedRulesHubInstaller
import com.lirix.app.feature.lyrics.SiteRuleEngine
import com.lirix.app.feature.lyrics.SiteRuleProbes
import com.lirix.app.platform.logError
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.rules.HubIndex
import com.lirix.app.rules.HubResult
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.i18n.LirixStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.prefs.Preferences

sealed interface DesktopHubCatalog {
    data object Loading : DesktopHubCatalog
    data class Failed(val error: HubError) : DesktopHubCatalog
    data class Ready(val index: HubIndex) : DesktopHubCatalog
}

/**
 * State holder for the Desktop Rules Hub dialog (SPEC-RULES-HUB-01 §6–§7, HUB-DESKTOP Slice 2).
 * Nothing touches the network until [loadOnce] / [load] is called when the user opens the dialog.
 */
class DesktopRulesHubController(
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val client: RulesHubClient,
    private val runRule: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { rule, track ->
        SiteRuleEngine(rule, fetcher = RuleHttpClient).resolve(track, allowDraft = true)
    },
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val _catalog = MutableStateFlow<DesktopHubCatalog>(DesktopHubCatalog.Loading)
    val catalog: StateFlow<DesktopHubCatalog> = _catalog.asStateFlow()

    val installed: StateFlow<Map<String, CustomLyricsRuleEntity>> = db.lyricsDao().observeAllRules()
        .map { rules -> rules.associateBy { it.id } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private val _askAnyway = MutableStateFlow<HubEntry?>(null)
    val askAnyway: StateFlow<HubEntry?> = _askAnyway.asStateFlow()

    private var started = false

    fun loadOnce() {
        if (!started) load()
    }

    fun load() {
        started = true
        _catalog.value = DesktopHubCatalog.Loading
        scope.launch {
            _catalog.value = when (val r = withContext(Dispatchers.IO) { client.loadIndex() }) {
                is HubResult.Ok -> DesktopHubCatalog.Ready(r.value)
                is HubResult.Failed -> DesktopHubCatalog.Failed(r.error)
            }
        }
    }

    fun install(entry: HubEntry) {
        if (entry.hubId in _busy.value) return
        _busy.update { it + entry.hubId }
        _feedback.value = null
        scope.launch {
            try {
                val library = withContext(Dispatchers.IO) { db.musicDao().getRecentTracks(PROBE_LIBRARY_SIZE) }
                val blacklist = withContext(Dispatchers.IO) {
                    runCatching { db.blacklistDao().getActiveRules() }.getOrDefault(emptyList())
                }
                val probes = SiteRuleProbes.pickProbes(
                    target = null,
                    boundText = "",
                    library = library,
                    cyrillic = "ru" in entry.language,
                    blacklist = blacklist
                )
                val result = withContext(Dispatchers.IO) {
                    SharedRulesHubInstaller.install(
                        db = db,
                        entry = entry,
                        probes = probes,
                        load = { client.loadRule(it) },
                        run = runRule,
                        now = clock()
                    )
                }
                when (result) {
                    is HubRuleInstallResult.Activated -> {
                        _feedback.value = LirixStrings.message("Правило «{0}» включено", entry.name)
                    }
                    is HubRuleInstallResult.NotActivated -> {
                        if (result.check == HubRuleCheck.NothingFound && result.draftSaved) {
                            _askAnyway.value = entry
                        } else if (result.check == HubRuleCheck.NothingFound) {
                            _feedback.value = LirixStrings.message(
                                "Новую версию «{0}» не удалось проверить, работает прежняя",
                                entry.name
                            )
                        } else {
                            _feedback.value = LirixStrings.message("«{0}» не прошло проверку и не включено", entry.name)
                        }
                    }
                    is HubRuleInstallResult.Refused -> {
                        _feedback.value = when (val err = result.error) {
                            is HubError.VersionDowngrade -> LirixStrings.message(
                                "«{0}» отклонено: версия v{1} ниже установленной v{2}",
                                entry.name,
                                err.offeredVersion,
                                err.installedVersion
                            )
                            else -> LirixStrings.message("«{0}» отклонено: файл не прошёл проверку", entry.name)
                        }
                    }
                    HubRuleInstallResult.ChangedByUser -> {
                        _feedback.value = LirixStrings.message("Вы меняли «{0}», правило оставлено как есть", entry.name)
                    }
                    is HubRuleInstallResult.UpdatedStaysOff -> {
                        _feedback.value = LirixStrings.message(
                            "«{0}» обновлено и осталось выключенным, как вы его оставили",
                            entry.name
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError(TAG, "Rules hub install failed for ${entry.hubId}", e)
                _feedback.value = LirixStrings.message("«{0}» не прошло проверку и не включено", entry.name)
            } finally {
                _busy.update { it - entry.hubId }
            }
        }
    }

    fun activateAnyway(entry: HubEntry) {
        _askAnyway.value = null
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                SharedRulesHubInstaller.activateDraft(db, SharedRulesHubInstaller.ruleId(entry.hubId), now = clock())
            }
            if (done) {
                _feedback.value = LirixStrings.message("Правило «{0}» включено", entry.name)
            }
        }
    }

    fun dismissAskAnyway() {
        _askAnyway.value = null
    }

    fun dismissFeedback() {
        _feedback.value = null
    }

    companion object {
        private const val TAG = "DesktopRulesHub"
        private const val PROBE_LIBRARY_SIZE = 300
        /** Parity with Android 1.5.4 (versionCode 22) so shared catalog rules are eligible on Desktop. */
        const val APP_VERSION_CODE = 22

        fun createDefault(
            db: AppDatabase,
            scope: CoroutineScope,
            preferences: Preferences = Preferences.userRoot().node("com/lirix/app/rules_hub"),
            ruleFetcher: RuleFetcher = RuleHttpClient
        ): DesktopRulesHubController = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = RulesHubClient(
                transport = HubHttpTransport(),
                trustedKeys = RulesHubClient.pinnedKeys(),
                appVersionCode = APP_VERSION_CODE,
                watermarkStore = DesktopRulesHubWatermarkStore(preferences)
            ),
            runRule = { rule, track -> SiteRuleEngine(rule, fetcher = ruleFetcher).resolve(track, allowDraft = true) }
        )
    }
}
