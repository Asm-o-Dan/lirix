package com.lirix.app.feature.lyrics

import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.rules.HubResult
import com.lirix.app.rules.HubRule
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.Locale

/** Where a Rules Hub catalog entry stands against what is stored locally. Spec: rules_hub_v1.md §6–§7. */
enum class HubRuleInstallState {
    NOT_INSTALLED,
    INSTALLED,
    UPDATE_AVAILABLE,
    /** A newer version exists, but the user changed the installed rule: it is left alone (AGENTS 7.1). */
    CHANGED_BY_USER
}

sealed interface HubRuleCheck {
    data object Passed : HubRuleCheck
    /** The rule answered for a song with the wrong or a repeated block, or with nothing. */
    data object Failed : HubRuleCheck
    /** No library song was found on the site: the user may still switch it on explicitly. */
    data object NothingFound : HubRuleCheck
}

sealed interface HubRuleInstallResult {
    data class Activated(val rule: CustomLyricsRuleEntity) : HubRuleInstallResult
    /** Saved as a draft (fresh install) or not applied (update); [check] explains why. */
    data class NotActivated(val check: HubRuleCheck, val draftSaved: Boolean) : HubRuleInstallResult
    data class Refused(val error: HubError) : HubRuleInstallResult
    data object ChangedByUser : HubRuleInstallResult
    /** The new version passed and is stored, but stays off: the user switched this rule off (AGENTS 7.1). */
    data class UpdatedStaysOff(val rule: CustomLyricsRuleEntity) : HubRuleInstallResult
}

/**
 * Cross-platform (Android + Desktop) Rules Hub installer on `kotlinx.serialization.json` + Room KMP:
 * - Installs rules as `DRAFT` (`isEnabled = false`) and switches them on only after verifying them
 *   against up to 3 library tracks via [SiteRuleEngine] / [SiteRuleProbes].
 * - Rejects version downgrades before any network fetch (`HubError.VersionDowngrade`).
 * - Never overwrites a rule edited by the user (`HubRuleInstallResult.ChangedByUser`, AGENTS 7.1).
 * - Preserves an explicitly switched-off rule's disabled state on update (`UpdatedStaysOff`).
 */
object SharedRulesHubInstaller {
    const val AUTHOR = "hub"
    private val lenientJson = Json { isLenient = true; ignoreUnknownKeys = true }

    fun ruleId(hubId: String): String =
        "hub_" + hubId.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_') + "_" +
            RulesHubClient.sha256Hex(hubId.toByteArray()).take(8)

    data class HubStamp(val hubId: String, val version: Int, val sha256: String, val fingerprint: String)

    /** Builds the stored v2 rule JSON with the `hub` provenance stamp. */
    fun toEntity(hub: HubRule, active: Boolean, now: Long, createdAt: Long = now): CustomLyricsRuleEntity {
        val r = hub.rule
        val base = buildJsonObject {
            put("schemaVersion", 2)
            put("status", if (active) "ACTIVE" else "DRAFT")
            put("site", buildJsonObject {
                put("domain", hub.entry.domain)
                put("name", hub.entry.name)
            })
            r.searchUrlTemplate?.takeIf { it.isNotBlank() }?.let { template ->
                put("search", buildJsonObject {
                    put("urlTemplate", template)
                    r.searchResultSelector?.takeIf { it.isNotBlank() }?.let { put("resultListSelector", it) }
                })
            }
            put("content", buildJsonObject {
                put("mode", hub.entry.mode)
                put("contentSelector", r.contentSelector)
                r.chordsSelector?.takeIf { it.isNotBlank() }?.let { put("chordsSelector", it) }
                put("stripSelectors", JsonArray(r.stripSelectors.map { JsonPrimitive(it) }))
                put("lineBreakStrategy", "PRESERVE_BR")
            })
        }
        val fp = fingerprint(base.toString(), hub.entry.domain, hub.entry.name)
        val stamped = JsonObject(
            base + ("hub" to buildJsonObject {
                put("id", hub.entry.hubId)
                put("version", hub.entry.version)
                put("sha256", hub.entry.sha256)
                put("fingerprint", fp)
            })
        )
        return CustomLyricsRuleEntity(
            id = ruleId(hub.entry.hubId),
            domain = hub.entry.domain,
            name = hub.entry.name,
            ruleJson = stamped.toString(),
            isEnabled = active,
            priority = 100,
            author = AUTHOR,
            version = hub.entry.version,
            createdAt = createdAt,
            updatedAt = now
        )
    }

    /** Behavioral fingerprint (excludes `status` / enabled state): divergence means the user edited the rule. */
    fun fingerprint(ruleJson: String, domain: String, name: String): String {
        val c = SiteRuleEngine.parseConfig(ruleJson, domain, name)
        val canonical = listOf(
            c.domain,
            c.mode.uppercase(Locale.ROOT),
            c.contentSelector,
            c.stripSelectors.joinToString("\u0001"),
            c.chordsSelector.orEmpty(),
            c.searchUrlTemplate.orEmpty(),
            c.searchResultSelector.orEmpty()
        ).joinToString("\u0000")
        return RulesHubClient.sha256Hex(canonical.toByteArray(Charsets.UTF_8))
    }

    fun stamp(rule: CustomLyricsRuleEntity): HubStamp? = runCatching {
        val root = lenientJson.parseToJsonElement(rule.ruleJson) as? JsonObject ?: return null
        val hub = root["hub"] as? JsonObject ?: return null
        val id = (hub["id"] as? JsonPrimitive)?.contentOrNull ?: return null
        val version = (hub["version"] as? JsonPrimitive)?.intOrNull ?: return null
        val sha256 = (hub["sha256"] as? JsonPrimitive)?.contentOrNull ?: return null
        val fp = (hub["fingerprint"] as? JsonPrimitive)?.contentOrNull ?: return null
        HubStamp(id, version, sha256, fp)
    }.getOrNull()

    fun isChangedByUser(rule: CustomLyricsRuleEntity): Boolean {
        val s = stamp(rule) ?: return true
        return s.fingerprint != fingerprint(rule.ruleJson, rule.domain, rule.name)
    }

    fun installedVersion(rule: CustomLyricsRuleEntity): Int =
        maxOf(stamp(rule)?.version ?: 0, rule.version)

    fun isDraft(rule: CustomLyricsRuleEntity): Boolean =
        SiteRuleEngine.parseConfig(rule.ruleJson, rule.domain, rule.name).status.equals("DRAFT", ignoreCase = true)

    fun isSwitchedOff(rule: CustomLyricsRuleEntity): Boolean =
        !rule.isEnabled && !isDraft(rule)

    fun state(entry: HubEntry, installed: CustomLyricsRuleEntity?): HubRuleInstallState {
        if (installed == null) return HubRuleInstallState.NOT_INSTALLED
        val s = stamp(installed)
        val newer = s == null || entry.version > installedVersion(installed)
        return when {
            !newer -> HubRuleInstallState.INSTALLED
            isChangedByUser(installed) -> HubRuleInstallState.CHANGED_BY_USER
            else -> HubRuleInstallState.UPDATE_AVAILABLE
        }
    }

    /**
     * Verifies [rule] against up to three library songs. Any mismatched text or repeated block
     * across two songs (page frame) fails the check.
     */
    suspend fun check(
        rule: CustomLyricsRuleEntity,
        mode: String,
        probes: List<SiteRuleProbe>,
        run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome
    ): HubRuleCheck {
        val passed = mutableListOf<String>()
        for (probe in probes) {
            val outcome = run(rule, probe.track)
            when (SiteRuleProbes.judgeProbe(mode, "", probe, outcome)) {
                SiteProbeVerdict.FAILED -> return HubRuleCheck.Failed
                SiteProbeVerdict.PASSED -> {
                    val text = (outcome as RuleOutcome.Success).text
                    if (passed.any { SiteRuleProbes.blockOverlap(it, text) > SiteRuleProbes.PROBE_MAX_OVERLAP }) {
                        return HubRuleCheck.Failed
                    }
                    passed += text
                }
                SiteProbeVerdict.INCONCLUSIVE -> Unit
            }
        }
        return if (passed.isEmpty()) HubRuleCheck.NothingFound else HubRuleCheck.Passed
    }

    /**
     * Installs or updates [entry]. Network and probes run through [load] and [run].
     * A fresh install is stored as `DRAFT` first; an update leaves the working rule untouched
     * until the new version passes verification.
     */
    suspend fun install(
        db: AppDatabase,
        entry: HubEntry,
        probes: List<SiteRuleProbe>,
        load: suspend (HubEntry) -> HubResult<HubRule>,
        run: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome,
        now: Long = System.currentTimeMillis()
    ): HubRuleInstallResult {
        val dao = db.lyricsDao()
        val installed = dao.getRuleById(ruleId(entry.hubId))
        if (installed != null && isChangedByUser(installed)) return HubRuleInstallResult.ChangedByUser
        if (installed != null) {
            val currentVersion = installedVersion(installed)
            if (entry.version < currentVersion) {
                return HubRuleInstallResult.Refused(HubError.VersionDowngrade(entry.version, currentVersion))
            }
        }
        val hub = when (val r = load(entry)) {
            is HubResult.Failed -> return HubRuleInstallResult.Refused(r.error)
            is HubResult.Ok -> r.value
        }
        val createdAt = installed?.createdAt ?: now
        val draft = toEntity(hub, active = false, now = now, createdAt = createdAt)
        val switchedOff = installed != null && isSwitchedOff(installed)
        val replacesDraft = installed == null || (!installed.isEnabled && !switchedOff)
        if (replacesDraft) dao.saveRule(draft)
        return when (val verdict = check(draft, entry.mode, probes, run)) {
            HubRuleCheck.Passed -> if (switchedOff) {
                toEntity(hub, active = true, now = now, createdAt = createdAt).copy(isEnabled = false)
                    .also { dao.saveRule(it) }
                    .let { HubRuleInstallResult.UpdatedStaysOff(it) }
            } else {
                toEntity(hub, active = true, now = now, createdAt = createdAt)
                    .also { dao.saveRule(it) }
                    .let { HubRuleInstallResult.Activated(it) }
            }
            else -> HubRuleInstallResult.NotActivated(verdict, draftSaved = replacesDraft)
        }
    }

    /** User's explicit "Switch on anyway" for a hub draft when no library song was found on the site. */
    suspend fun activateDraft(db: AppDatabase, id: String, now: Long = System.currentTimeMillis()): Boolean {
        val dao = db.lyricsDao()
        val rule = dao.getRuleById(id) ?: return false
        if (rule.author != AUTHOR) return false
        val root = runCatching { lenientJson.parseToJsonElement(rule.ruleJson) as? JsonObject }.getOrNull() ?: return false
        val updated = JsonObject(root + ("status" to JsonPrimitive("ACTIVE"))).toString()
        dao.saveRule(rule.copy(ruleJson = updated, isEnabled = true, updatedAt = now))
        return true
    }
}
