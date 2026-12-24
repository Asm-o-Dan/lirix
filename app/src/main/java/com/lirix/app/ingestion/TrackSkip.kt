package com.lirix.app.ingestion

import android.app.Notification
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import timber.log.Timber

/** The player [packageName] was asked for another track in every way there is and nothing changed. */
data class SkipRefusal(val packageName: String, val isNext: Boolean)

/** What a player's session says at one moment; compared before and after a command. */
internal data class SessionMark(
    val title: String?, val artist: String?, val mediaId: String?, val state: Int, val positionMs: Long
) {
    /** The player took the command: another track, loading, or the same track from the start. */
    fun reactedSince(before: SessionMark): Boolean =
        title != before.title || artist != before.artist || mediaId != before.mediaId ||
            (state != before.state && state in SWITCHING) || positionMs < before.positionMs - RESTART_MS

    companion object {
        private const val RESTART_MS = 1_500L
        private val SWITCHING = setOf(
            PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING, PlaybackState.STATE_SKIPPING_TO_NEXT,
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM
        )

        fun of(metadata: MediaMetadata?, state: PlaybackState?, nowMs: Long = SystemClock.elapsedRealtime()) = SessionMark(
            metadata?.getString(MediaMetadata.METADATA_KEY_TITLE), metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID), state?.state ?: PlaybackState.STATE_NONE,
            when {
                state == null -> 0L
                state.state != PlaybackState.STATE_PLAYING || state.lastPositionUpdateTime <= 0L -> state.position
                else -> state.position + ((nowMs - state.lastPositionUpdateTime).coerceAtLeast(0L) * state.playbackSpeed).toLong()
            }
        )

        fun of(controller: MediaController) = of(controller.metadata, controller.playbackState)
    }
}

/** The "next" / "previous" buttons players put into their own media notification. */
internal object NotificationSkip {
    private val NEXT = listOf("next", "след", "далее", "вперед", "вперёд")
    private val PREVIOUS = listOf("prev", "пред", "назад")

    /** [iconName] is the resource name of the icon: unlike [title] it does not depend on the phone's language. */
    fun matches(isNext: Boolean, iconName: String?, title: String?): Boolean {
        val words = if (isNext) NEXT else PREVIOUS
        return listOfNotNull(iconName, title).any { label -> words.any { label.lowercase().contains(it) } }
    }

    /** Presses the button of the notification that belongs to [token]; false when there is none. */
    fun press(context: Context, notifications: Array<out StatusBarNotification>, packageName: String, token: MediaSession.Token, isNext: Boolean): Boolean {
        val action = notifications.asSequence()
            .filter { it.packageName == packageName && sessionToken(it.notification) == token }
            .flatMap { it.notification.actions.orEmpty().asSequence() }
            .firstOrNull { matches(isNext, iconName(context, packageName, it), it.title?.toString()) } ?: return false
        return try {
            action.actionIntent?.send() ?: return false
            true
        } catch (e: Exception) {
            Timber.tag("NotificationSkip").w(e, "Player %s cancelled its notification button", packageName)
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun sessionToken(notification: Notification): MediaSession.Token? =
        notification.extras?.getParcelable(Notification.EXTRA_MEDIA_SESSION)

    private fun iconName(context: Context, packageName: String, action: Notification.Action): String? = try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) null
        else action.getIcon()?.takeIf { it.type == android.graphics.drawable.Icon.TYPE_RESOURCE }
            ?.let { context.packageManager.getResourcesForApplication(packageName).getResourceEntryName(it.resId) }
    } catch (_: Exception) {
        null // The player is not visible to this app or ships obfuscated resources: its title is still checked.
    }
}
