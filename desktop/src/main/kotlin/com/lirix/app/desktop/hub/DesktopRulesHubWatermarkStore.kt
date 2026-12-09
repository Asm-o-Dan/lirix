package com.lirix.app.desktop.hub

import com.lirix.app.rules.HubWatermarkStore
import java.util.prefs.Preferences

/**
 * Persists the highest accepted Rules Hub index `generatedAt` timestamp on Desktop
 * via Java [Preferences], blocking rollback replays of older signed indices (LRX-05 / T6).
 */
class DesktopRulesHubWatermarkStore(
    private val preferences: Preferences = Preferences.userRoot().node("com/lirix/app/rules_hub")
) : HubWatermarkStore {

    @Synchronized
    override fun lastAcceptedGeneratedAt(): Long =
        preferences.getLong(KEY_LAST_GENERATED_AT, 0L).coerceAtLeast(0L)

    @Synchronized
    override fun recordAcceptedGeneratedAt(generatedAt: Long) {
        if (generatedAt <= 0L) return
        val current = lastAcceptedGeneratedAt()
        if (generatedAt > current) {
            preferences.putLong(KEY_LAST_GENERATED_AT, generatedAt)
            runCatching { preferences.flush() }
        }
    }

    companion object {
        internal const val KEY_LAST_GENERATED_AT = "last_accepted_generated_at"
    }
}
