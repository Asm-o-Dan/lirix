package com.lirix.app.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleOutcome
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
import java.util.Locale

sealed interface SiteRulesEvent {
    data class Checked(val row: SiteRuleRow, val result: SiteRuleCheck) : SiteRulesEvent
    data class Deleted(val domain: String) : SiteRulesEvent
    data class Failed(val domain: String) : SiteRulesEvent
}

/** Settings → Lyrics sources. Nothing is sent anywhere unless the user taps "Check". */
class SiteRulesViewModel(
    private val db: AppDatabase,
    private val run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome,
    private val cyrillic: Boolean = Locale.getDefault().language == "ru"
) : ViewModel() {
    /** Null until the database answers, so the screen does not flash "no rules". */
    val rows: StateFlow<List<SiteRuleRow>?> = db.lyricsDao().observeAllRules()
        .map { SiteRules.rows(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy

    private val _events = MutableSharedFlow<SiteRulesEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SiteRulesEvent> = _events

    fun setEnabled(row: SiteRuleRow, enabled: Boolean) = act(row) {
        SiteRules.setEnabled(db, row.rule.id, enabled)
    }

    fun delete(row: SiteRuleRow) = act(row) {
        SiteRules.delete(db, row.rule.id).also { if (it) _events.emit(SiteRulesEvent.Deleted(row.rule.domain)) }
    }

    fun enableUnchecked(row: SiteRuleRow) = act(row) {
        SiteRules.enableUnchecked(db, row.rule.id)
    }

    /** Tries the rule on up to three library songs; their titles and artists go to that site only. */
    fun check(row: SiteRuleRow) = act(row) {
        val library = db.musicDao().getRecentTracks(PROBE_LIBRARY_SIZE)
        val blacklist = runCatching { db.blacklistDao().getActiveRules() }.getOrDefault(emptyList())
        val probes = TeachAutoRule.pickProbes(null, "", library, cyrillic = cyrillic, blacklist = blacklist)
        val result = SiteRules.check(db, row.rule.id, probes, run)
        _events.emit(SiteRulesEvent.Checked(row, result))
        true
    }

    private fun act(row: SiteRuleRow, block: suspend () -> Boolean) {
        val id = row.rule.id
        if (id in _busy.value) return
        _busy.update { it + id }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Lyrics sources: action failed")
                _events.emit(SiteRulesEvent.Failed(row.rule.domain))
            } finally {
                _busy.update { it - id }
            }
        }
    }

    companion object {
        private const val PROBE_LIBRARY_SIZE = 300

        /** Rules taught on script-built sites need the hidden renderer, as in Teach Mode. */
        fun provideFactory(appContext: android.content.Context, db: AppDatabase): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SiteRulesViewModel(
                db,
                run = { rule, track ->
                    CustomRuleLyricsProvider(rule, explicitRenderer = com.lirix.app.ui.RuleWebViewRenderer(appContext, rule.domain))
                        .resolve(track, allowDraft = true)
                }
            ) as T
        }
    }
}
