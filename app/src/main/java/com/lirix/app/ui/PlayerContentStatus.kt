package com.lirix.app.ui

import androidx.annotation.StringRes
import com.lirix.app.R

/**
 * What the source line on top of the player says about the words on screen. Missing and failed
 * lookups are not listed here: that feedback belongs beside its retry action in the content area.
 *
 * @property standalone the label replaces the whole line («Офлайн · кэш») instead of following the source.
 */
internal enum class PlayerSourceStatus(@StringRes val labelRes: Int, val standalone: Boolean = false) {
    SYNCED(R.string.player_status_synced),
    UNSYNCED(R.string.player_status_unsynced),
    SEARCHING(R.string.player_status_searching),
    OFFLINE_CACHE(R.string.player_status_offline_cache, standalone = true),
    OFFLINE(R.string.player_status_offline, standalone = true)
}

internal fun playerSourceStatus(timed: Boolean, plain: Boolean, searching: Boolean, offline: Boolean): PlayerSourceStatus? = when {
    offline -> if (timed || plain) PlayerSourceStatus.OFFLINE_CACHE else PlayerSourceStatus.OFFLINE
    timed -> PlayerSourceStatus.SYNCED
    plain -> PlayerSourceStatus.UNSYNCED
    searching -> PlayerSourceStatus.SEARCHING
    else -> null
}
