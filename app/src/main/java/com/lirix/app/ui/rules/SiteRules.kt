package com.lirix.app.ui.rules

import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.RuleProbe
import com.lirix.app.ui.hub.HubCheck
import com.lirix.app.ui.hub.RulesHubInstaller
import org.json.JSONObject
import java.util.Locale

/** Whether a site rule takes part in automatic lyrics search. */
enum class SiteRuleState { ON, OFF, DRAFT }

/** Where a rule came from: the user's own (Teach Mode, import), the rules hub, or the app. */
enum class SiteRuleOrigin { OWN, HUB, BUILT_IN }

data class SiteRuleRow(
    val rule: CustomLyricsRuleEntity,
    val mode: String,
    val state: SiteRuleState,
    val origin: SiteRuleOrigin
)

sealed interface SiteRuleCheck {
    /** Passed; [activated] is true when a draft was switched on by it. */
    data class Passed(val activated: Boolean) : SiteRuleCheck
    data object Failed : SiteRuleCheck
    /** No library song was found on the site: only the user can decide to switch it on. */
    data object NothingFound : SiteRuleCheck
    /** The rule was changed, switched or deleted during the check: nothing was written (7.1). */
    data object Changed : SiteRuleCheck
}

/**
 * Settings → Lyrics sources (intake SITE_RULES_SOURCES_20261118). Switching off is the user's
 * choice and is never undone by automatic processes; a draft is switched on only by a passed
 * check or by an explicit "switch on without a check" (AGENTS 7.1, 7.4).
 */
object SiteRules {

    fun rowOf(rule: CustomLyricsRuleEntity): SiteRuleRow {
        val config = CustomRuleLyricsProvider.parseConfig(rule.ruleJson, rule.domain, rule.name)
        val draft = config.status.equals("DRAFT", ignoreCase = true)
        val state = when {
            draft -> SiteRuleState.DRAFT
            rule.isEnabled -> SiteRuleState.ON
            else -> SiteRuleState.OFF
        }
        val origin = when {
            rule.isBuiltIn -> SiteRuleOrigin.BUILT_IN
            rule.author == RulesHubInstaller.AUTHOR && RulesHubInstaller.stamp(rule) != null -> SiteRuleOrigin.HUB
            else -> SiteRuleOrigin.OWN
        }
        return SiteRuleRow(rule, config.mode.uppercase(Locale.ROOT), state, origin)
    }

    /** Sorted by site, then type, so rules of one site stay together. */
    fun rows(rules: List<CustomLyricsRuleEntity>): List<SiteRuleRow> =
        rules.map(::rowOf).sortedWith(compareBy({ it.rule.domain.lowercase(Locale.ROOT) }, { it.mode }, { it.rule.id }))

    /**
     * Switches a working rule off or back on. A draft is refused here: it needs [check] first.
     * Returns false when nothing was changed.
     */
    suspend fun setEnabled(db: AppDatabase, id: String, enabled: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        val dao = db.lyricsDao()
        val rule = dao.getRuleById(id) ?: return false
        if (rowOf(rule).state == SiteRuleState.DRAFT && enabled) return false
        if (rule.isEnabled == enabled) return false
        return dao.setRuleEnabled(id, enabled, now) > 0
    }

    /** The user's explicit "switch on without a check", offered only after [SiteRuleCheck.NothingFound]. */
    suspend fun enableUnchecked(db: AppDatabase, id: String, now: Long = System.currentTimeMillis()): Boolean {
        val dao = db.lyricsDao()
        val rule = dao.getRuleById(id) ?: return false
        dao.saveRule(rule.copy(ruleJson = withStatus(rule.ruleJson, "ACTIVE"), isEnabled = true, updatedAt = now))
        return true
    }

    /** Deletes the user's or a hub rule; a built-in rule can only be switched off. */
    suspend fun delete(db: AppDatabase, id: String): Boolean = db.lyricsDao().deleteRule(id) > 0

    /**
     * Tries the rule on library songs, like a rules hub install. A passed draft is switched on; a
     * rule the user switched off stays off. Nothing is written when the rule changed meanwhile.
     */
    suspend fun check(
        db: AppDatabase,
        id: String,
        probes: List<RuleProbe>,
        run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome,
        now: Long = System.currentTimeMillis()
    ): SiteRuleCheck {
        val dao = db.lyricsDao()
        val before = dao.getRuleById(id) ?: return SiteRuleCheck.Changed
        val row = rowOf(before)
        val result = RulesHubInstaller.check(before, row.mode, probes, run)
        val after = dao.getRuleById(id)
        if (after != before) return SiteRuleCheck.Changed
        return when (result) {
            HubCheck.Passed -> if (row.state == SiteRuleState.DRAFT) {
                dao.saveRule(before.copy(ruleJson = withStatus(before.ruleJson, "ACTIVE"), isEnabled = true, updatedAt = now))
                SiteRuleCheck.Passed(activated = true)
            } else SiteRuleCheck.Passed(activated = false)
            HubCheck.Failed -> SiteRuleCheck.Failed
            HubCheck.NothingFound -> SiteRuleCheck.NothingFound
        }
    }

    private fun withStatus(ruleJson: String, status: String): String =
        runCatching { JSONObject(ruleJson).put("status", status).toString() }.getOrDefault(ruleJson)
}
