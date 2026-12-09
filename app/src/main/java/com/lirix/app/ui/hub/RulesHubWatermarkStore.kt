package com.lirix.app.ui.hub

import android.content.Context
import android.content.SharedPreferences
import com.lirix.app.rules.HubWatermarkStore

/**
 * Device-local monotonic store for the highest accepted Rules Hub index `generatedAt` timestamp
 * (SPEC-RULES-HUB-01 / LRX-05 rollback protection).
 *
 * Kept out of Android cloud/device backup (`devicePrefs` in `AndroidBackupPolicyTest`) so restoring
 * an older backup cannot roll back the anti-downgrade watermark.
 */
class RulesHubWatermarkStore(
    private val prefs: SharedPreferences
) : HubWatermarkStore {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    override fun lastAcceptedGeneratedAt(): Long =
        prefs.getLong(KEY_LAST_GENERATED_AT, 0L).coerceAtLeast(0L)

    @Synchronized
    override fun recordAcceptedGeneratedAt(generatedAt: Long) {
        if (generatedAt <= 0L) return
        val current = lastAcceptedGeneratedAt()
        if (generatedAt > current) {
            prefs.edit().putLong(KEY_LAST_GENERATED_AT, generatedAt).apply()
        }
    }

    companion object {
        const val PREFS_NAME = "lirix_rules_hub"
        private const val KEY_LAST_GENERATED_AT = "last_accepted_generated_at"
    }
}
