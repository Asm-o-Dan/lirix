package com.lirix.app.feature.lrchub

import android.content.Context
import android.content.SharedPreferences
import com.lirix.app.lrchub.LrcHubCrypto
import com.lirix.app.lrchub.LrcHubIdentity
import com.lirix.app.lrchub.LrcHubUrlPolicy
import com.lirix.app.lrchub.LrcHubValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The LRC Hub switch, its address and this device's signing key.
 * Spec: .sdd/specs/lyrics-engine/lrc_hub_v1.md, section "Приватность".
 *
 * Off by default with the standard community server preconfigured: nothing is sent until the user
 * turns the switch on. Power users can override the address with their own https server. Both
 * preference files are device-only (excluded from backup and transfer): the key is a pseudonym of
 * this install, and liked/reported marks belong to that key.
 */
class LrcHubSettings(
    private val preferences: SharedPreferences,
    private val identityPreferences: SharedPreferences
) {
    private val _enabled = MutableStateFlow(preferences.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _baseUrl = MutableStateFlow(readStoredBaseUrl())
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private val _keyId = MutableStateFlow(identityPreferences.getString(KEY_ID, null)?.takeIf { it.length == 64 })
    /** Full key id of this device, or null while no key has been needed yet. */
    val keyId: StateFlow<String?> = _keyId.asStateFlow()

    private val _likedIds = MutableStateFlow(readIds(KEY_LIKED))
    val likedIds: StateFlow<Set<String>> = _likedIds.asStateFlow()

    private val _reportedIds = MutableStateFlow(readIds(KEY_REPORTED))
    val reportedIds: StateFlow<Set<String>> = _reportedIds.asStateFlow()

    fun setEnabled(value: Boolean) {
        preferences.edit().putBoolean(KEY_ENABLED, value).apply()
        _enabled.value = value
    }

    /**
     * Stores the normalised custom origin; returns the reason when [raw] is refused (nothing is
     * stored then). Blank or the default server address clears any custom override and restores
     * [DEFAULT_BASE_URL].
     */
    fun setBaseUrl(raw: String): LrcHubUrlPolicy.Violation? {
        if (raw.isBlank()) {
            preferences.edit().remove(KEY_BASE_URL).apply()
            _baseUrl.value = DEFAULT_BASE_URL
            return null
        }
        val origin = LrcHubUrlPolicy.normalize(raw) ?: return LrcHubUrlPolicy.violation(raw)
        if (origin == DEFAULT_BASE_URL) {
            preferences.edit().remove(KEY_BASE_URL).apply()
            _baseUrl.value = DEFAULT_BASE_URL
            return null
        }
        preferences.edit().putString(KEY_BASE_URL, origin).apply()
        _baseUrl.value = origin
        return null
    }

    /** Clears any custom server override and restores [DEFAULT_BASE_URL]. */
    fun resetBaseUrl() {
        setBaseUrl("")
    }

    /** True when the user has configured a server different from [DEFAULT_BASE_URL]. */
    fun isCustomBaseUrl(url: String = _baseUrl.value): Boolean =
        url.isNotBlank() && LrcHubUrlPolicy.normalize(url) != DEFAULT_BASE_URL

    /** The hub origin when the user has turned the hub on with an allowed address, otherwise null (no network). */
    fun activeOrigin(): String? = if (_enabled.value) LrcHubUrlPolicy.normalize(_baseUrl.value) else null

    fun isActive(): Boolean = activeOrigin() != null

    private fun readStoredBaseUrl(): String =
        preferences.getString(KEY_BASE_URL, null)
            ?.let(LrcHubUrlPolicy::normalize)
            ?: DEFAULT_BASE_URL

    /** The signing key, created on first use (the first publish, like or report) and kept on this device only. */
    @Synchronized
    fun getOrCreateIdentity(): LrcHubIdentity {
        storedIdentity()?.let { return it }
        return createIdentity()
    }

    /** A new key: earlier publications stay, but this device is no longer linked to them. Local marks are cleared. */
    @Synchronized
    fun rotateIdentity(): LrcHubIdentity {
        preferences.edit().remove(KEY_LIKED).remove(KEY_REPORTED).apply()
        _likedIds.value = emptySet()
        _reportedIds.value = emptySet()
        return createIdentity()
    }

    fun markLiked(entryId: String, liked: Boolean) {
        if (!LrcHubValidator.isEntryId(entryId)) return
        _likedIds.value = writeIds(KEY_LIKED, _likedIds.value.let { if (liked) it + entryId else it - entryId })
    }

    fun markReported(entryId: String) {
        if (!LrcHubValidator.isEntryId(entryId)) return
        _reportedIds.value = writeIds(KEY_REPORTED, _reportedIds.value + entryId)
    }

    private fun storedIdentity(): LrcHubIdentity? {
        val pkcs8 = identityPreferences.getString(KEY_PRIVATE, null) ?: return null
        val spki = identityPreferences.getString(KEY_PUBLIC, null) ?: return null
        return LrcHubCrypto.identityFrom(pkcs8, spki)
    }

    private fun createIdentity(): LrcHubIdentity {
        val identity = LrcHubCrypto.generateIdentity()
        // commit(): a key that signed a request must not be lost to a process kill before the write lands.
        identityPreferences.edit()
            .putString(KEY_PRIVATE, identity.privateKeyPkcs8Base64)
            .putString(KEY_PUBLIC, identity.publicKeyBase64)
            .putString(KEY_ID, identity.keyId)
            .commit()
        _keyId.value = identity.keyId
        return identity
    }

    private fun readIds(key: String): Set<String> =
        preferences.getString(key, "").orEmpty().split(',').filter(LrcHubValidator::isEntryId).toCollection(LinkedHashSet())

    /** Insertion-ordered and bounded, so the oldest marks are dropped first. */
    private fun writeIds(key: String, ids: Set<String>): Set<String> {
        val kept = ids.toList().takeLast(MAX_MARKS).toCollection(LinkedHashSet())
        preferences.edit().putString(key, kept.joinToString(",")).apply()
        return kept
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://lirix-lrc-hub.lirix-lrc-hub.workers.dev"
        const val PREFS_NAME = "lirix_lrc_hub"
        const val IDENTITY_PREFS_NAME = "lirix_lrc_hub_identity"
        const val MAX_MARKS = 500
        private const val KEY_ENABLED = "enabled"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_LIKED = "liked_entry_ids"
        private const val KEY_REPORTED = "reported_entry_ids"
        private const val KEY_PRIVATE = "private_pkcs8"
        private const val KEY_PUBLIC = "public_spki"
        private const val KEY_ID = "key_id"

        @Volatile private var instance: LrcHubSettings? = null

        /** One instance per process: the switch in Settings must reach background lookups at once. */
        fun of(context: Context): LrcHubSettings = instance ?: synchronized(this) {
            instance ?: context.applicationContext.let { app ->
                LrcHubSettings(app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                    app.getSharedPreferences(IDENTITY_PREFS_NAME, Context.MODE_PRIVATE))
            }.also { instance = it }
        }

        /** The instance installed by the application, or null in code paths without a context (then: no hub). */
        fun current(): LrcHubSettings? = instance
    }
}
