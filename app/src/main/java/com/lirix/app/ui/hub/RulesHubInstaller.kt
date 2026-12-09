package com.lirix.app.ui.hub

import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.rules.HubResult
import com.lirix.app.rules.HubRule
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.ProbeVerdict
import com.lirix.app.ui.RuleProbe
import com.lirix.app.ui.TeachAutoRule
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Where an index entry stands against what is stored. Spec: rules_hub_v1.md §6–§7. */
enum class HubInstallState {
    NOT_INSTALLED,
    INSTALLED,
    UPDATE_AVAILABLE,
    /** A newer version exists, but the user changed the installed rule: it is left alone (7.1). */
    CHANGED_BY_USER
}

sealed interface HubCheck {
    data object Passed : HubCheck
    /** The rule answered for a song with the wrong or a repeated block, or with nothing. */
    data object Failed : HubCheck
    /** No library song was found on the site: the user may still switch it on themselves. */
    data object NothingFound : HubCheck
}

sealed interface HubInstallResult {
    data class Activated(val rule: CustomLyricsRuleEntity) : HubInstallResult
    /** Saved as a draft (a fresh install) or not applied (an update); [check] says why. */
    data class NotActivated(val check: HubCheck, val draftSaved: Boolean) : HubInstallResult
    data class Refused(val error: HubError) : HubInstallResult
    data object ChangedByUser : HubInstallResult
    /** The new version passed and is stored, but stays off: the user switched this rule off (7.1). */
    data class UpdatedStaysOff(val rule: CustomLyricsRuleEntity) : HubInstallResult
}

/**
 * Installs rules from the hub as drafts and switches them on only after they found other songs of
 * the library (spec §6, owner request 2026-11-17). An update replaces the stored rule only when
 * the user has not changed it, and only after the new version passed the same check (§7).
 */
object RulesHubInstaller {
    const val AUTHOR = "hub"

    /**
     * Readable and unique: "a-b.com" and "a.b.com" read the same once sanitised, so a short hash
     * of the exact hub id keeps their rules apart (review 2026-11-18).
     */
    fun ruleId(hubId: String): String =
        "hub_" + hubId.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_') + "_" + RulesHubClient.sha256Hex(hubId.toByteArray()).take(8)

    data class HubStamp(val hubId: String, val version: Int, val sha256: String, val fingerprint: String)

    /** The app's rule JSON for a hub rule; `hub` records where it came from and what it looked like. */
    fun toEntity(hub: HubRule, active: Boolean, now: Long, createdAt: Long = now): CustomLyricsRuleEntity {
        val r = hub.rule
        val body = JSONObject().apply {
            put("schemaVersion", 2)
            put("status", if (active) "ACTIVE" else "DRAFT")
            put("site", JSONObject().put("domain", hub.entry.domain).put("name", hub.entry.name))
            r.searchUrlTemplate?.takeIf { it.isNotBlank() }?.let { template ->
                put("search", JSONObject().apply {
                    put("urlTemplate", template)
                    r.searchResultSelector?.takeIf { it.isNotBlank() }?.let { put("resultListSelector", it) }
                })
            }
            put("content", JSONObject().apply {
                put("mode", hub.entry.mode)
                put("contentSelector", r.contentSelector)
                r.chordsSelector?.takeIf { it.isNotBlank() }?.let { put("chordsSelector", it) }
                put("stripSelectors", JSONArray(r.stripSelectors))
                put("lineBreakStrategy", "PRESERVE_BR")
            })
        }
        val fingerprint = fingerprint(body.toString(), hub.entry.domain, hub.entry.name)
        body.put("hub", JSONObject().put("id", hub.entry.hubId).put("version", hub.entry.version)
            .put("sha256", hub.entry.sha256).put("fingerprint", fingerprint))
        return CustomLyricsRuleEntity(
            id = ruleId(hub.entry.hubId), domain = hub.entry.domain, name = hub.entry.name, ruleJson = body.toString(),
            isEnabled = active, priority = 100, author = AUTHOR, version = hub.entry.version, createdAt = createdAt, updatedAt = now
        )
    }

    /** What the rule does (not its status): a change here after install means the user edited it. */
    fun fingerprint(ruleJson: String, domain: String, name: String): String {
        val c = CustomRuleLyricsProvider.parseConfig(ruleJson, domain, name)
        val canonical = listOf(
            c.domain, c.mode.uppercase(Locale.ROOT), c.contentSelector, c.stripSelectors.joinToString("\u0001"),
            c.chordsSelector.orEmpty(), c.searchUrlTemplate.orEmpty(), c.searchResultSelector.orEmpty()
        ).joinToString("\u0000")
        return RulesHubClient.sha256Hex(canonical.toByteArray(Charsets.UTF_8))
    }

    fun stamp(rule: CustomLyricsRuleEntity): HubStamp? = runCatching {
        val hub = JSONObject(rule.ruleJson).optJSONObject("hub") ?: return null
        HubStamp(hub.getString("id"), hub.getInt("version"), hub.getString("sha256"), hub.getString("fingerprint"))
    }.getOrNull()

    fun isChangedByUser(rule: CustomLyricsRuleEntity): Boolean {
        val stamp = stamp(rule) ?: return true // Teach Mode or an import rewrote it: it is the user's rule now
        return stamp.fingerprint != fingerprint(rule.ruleJson, rule.domain, rule.name)
    }

    fun installedVersion(rule: CustomLyricsRuleEntity): Int =
        maxOf(stamp(rule)?.version ?: 0, rule.version)

    fun state(entry: HubEntry, installed: CustomLyricsRuleEntity?): HubInstallState {
        if (installed == null) return HubInstallState.NOT_INSTALLED
        val stamp = stamp(installed)
        val newer = stamp == null || entry.version > installedVersion(installed)
        return when {
            !newer -> HubInstallState.INSTALLED
            isChangedByUser(installed) -> HubInstallState.CHANGED_BY_USER
            else -> HubInstallState.UPDATE_AVAILABLE
        }
    }

    /**
     * Tries the rule on up to three library songs. Any wrong answer fails it; it also fails when
     * two songs got the same block (a rule that grabs the page frame, acceptance A12).
     */
    suspend fun check(
        rule: CustomLyricsRuleEntity,
        mode: String,
        probes: List<RuleProbe>,
        run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome
    ): HubCheck {
        val passed = mutableListOf<String>()
        for (probe in probes) {
            val outcome = run(rule, probe.track)
            when (TeachAutoRule.judgeProbe(mode, "", probe, outcome)) {
                ProbeVerdict.FAILED -> return HubCheck.Failed
                ProbeVerdict.PASSED -> {
                    val text = (outcome as RuleOutcome.Success).text
                    if (passed.any { TeachAutoRule.blockOverlap(it, text) > TeachAutoRule.PROBE_MAX_OVERLAP }) return HubCheck.Failed
                    passed += text
                }
                ProbeVerdict.INCONCLUSIVE -> Unit
            }
        }
        return if (passed.isEmpty()) HubCheck.NothingFound else HubCheck.Passed
    }

    /**
     * Installs or updates [entry]. Network and checks run through [load] and [run]; the database
     * is written only here, and an update that fails its check leaves the old rule working.
     */
    suspend fun install(
        db: AppDatabase,
        entry: HubEntry,
        probes: List<RuleProbe>,
        load: suspend (HubEntry) -> HubResult<HubRule>,
        run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome,
        now: Long = System.currentTimeMillis()
    ): HubInstallResult {
        val dao = db.lyricsDao()
        val installed = dao.getRuleById(ruleId(entry.hubId))
        if (installed != null && isChangedByUser(installed)) return HubInstallResult.ChangedByUser
        if (installed != null) {
            val currentVersion = installedVersion(installed)
            if (entry.version < currentVersion) {
                return HubInstallResult.Refused(HubError.VersionDowngrade(entry.version, currentVersion))
            }
        }
        val hub = when (val r = load(entry)) {
            is HubResult.Failed -> return HubInstallResult.Refused(r.error)
            is HubResult.Ok -> r.value
        }
        val createdAt = installed?.createdAt ?: now
        val draft = toEntity(hub, active = false, now = now, createdAt = createdAt)
        // A fresh install (or a draft checked again) is visible as a draft at once; an update of a
        // working rule waits for its check, so the old version keeps working meanwhile.
        // A rule the user switched off (Settings → Lyrics sources) is not a draft: it is updated
        // only after the check, and stays off.
        val switchedOff = installed != null && !installed.isEnabled &&
            !CustomRuleLyricsProvider.parseConfig(installed.ruleJson, installed.domain, installed.name).status.equals("DRAFT", ignoreCase = true)
        val replacesDraft = installed == null || (!installed.isEnabled && !switchedOff)
        if (replacesDraft) dao.saveRule(draft)
        return when (val check = check(draft, entry.mode, probes, run)) {
            HubCheck.Passed -> if (switchedOff) {
                toEntity(hub, active = true, now = now, createdAt = createdAt).copy(isEnabled = false)
                    .also { dao.saveRule(it) }.let { HubInstallResult.UpdatedStaysOff(it) }
            } else toEntity(hub, active = true, now = now, createdAt = createdAt)
                .also { dao.saveRule(it) }.let { HubInstallResult.Activated(it) }
            else -> HubInstallResult.NotActivated(check, draftSaved = replacesDraft)
        }
    }

    /** "Switch on anyway" after [HubCheck.NothingFound]: the user's explicit choice. */
    suspend fun activateDraft(db: AppDatabase, id: String, now: Long = System.currentTimeMillis()): Boolean {
        val dao = db.lyricsDao()
        val rule = dao.getRuleById(id) ?: return false
        if (rule.author != AUTHOR) return false
        val json = JSONObject(rule.ruleJson).put("status", "ACTIVE").toString()
        dao.saveRule(rule.copy(ruleJson = json, isEnabled = true, updatedAt = now))
        return true
    }
}
