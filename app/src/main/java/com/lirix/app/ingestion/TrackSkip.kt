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
    fun reactedSince(before: SessionMark): Boolean = !sameSongAs(before) || mediaId != before.mediaId ||
            (state != before.state && state in SWITCHING) || positionMs < before.positionMs - RESTART_MS

    fun sameSongAs(other: SessionMark): Boolean = title == other.title && artist == other.artist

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

/**
 * Sessions that repeat another session of the same player but do not control it. Android opens one for
 * the retired RemoteControlClient, which Telegram before 13.3 still uses on MIUI and HyperOS: it shows
 * the same song, lists ⏮ and ⏭, accepts every command and passes none of them on.
 */
internal object EmptySessions {
    private const val LEGACY_TAG = "MediaSessionHelper-"

    fun isLegacy(session: MediaController): Boolean = tagOf(session)?.startsWith(LEGACY_TAG) == true

    /** [sessions] without the empty ones; a player that has nothing else keeps its only session. */
    fun dropFrom(sessions: List<MediaController>): List<MediaController> {
        if (sessions.size < 2) return sessions
        val real = sessions.filter { !isLegacy(it) && it.metadata != null && it.playbackState != null }.mapTo(HashSet()) { it.packageName }
        return sessions.filterNot { it.packageName in real && isLegacy(it) }
    }

    fun tagOf(session: MediaController): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) session.tag else null
    } catch (_: Exception) {
        null // The player closed the session a moment ago.
    }
}

/** What happened to one press of ⏮ or ⏭, for the diagnostic report. It never names the song. */
internal class SkipTrace(private val isNext: Boolean, private val player: String) {
    private val sessions = mutableListOf<String>()
    private val steps = mutableListOf<String>()

    fun session(controller: MediaController, chosen: Boolean, dropped: Boolean, ownsNotification: Boolean) {
        val state = controller.playbackState
        val actions = state?.actions ?: 0L
        sessions += listOfNotNull(
            (EmptySessions.tagOf(controller) ?: "session").take(48),
            "state ${state?.state ?: "none"}",
            "can" + listOf(
                " next" to PlaybackState.ACTION_SKIP_TO_NEXT, " previous" to PlaybackState.ACTION_SKIP_TO_PREVIOUS, " seek" to PlaybackState.ACTION_SEEK_TO
            ).filter { actions and it.second != 0L }.joinToString("") { it.first }.ifEmpty { " nothing" },
            "no metadata".takeIf { controller.metadata == null },
            "owns the notification".takeIf { ownsNotification },
            "empty, ignored".takeIf { dropped },
            "asked first".takeIf { chosen }
        ).joinToString(", ")
    }

    fun step(what: String) { steps += what }

    fun lines(): List<String> = listOf("${if (isNext) "Next" else "Previous"} in $player") +
        sessions.mapIndexed { index, line -> "Session ${index + 1}: $line" } + steps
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

    /** The sessions that the player's own media notifications control. */
    fun sessionsOf(notifications: Array<out StatusBarNotification>, packageName: String): Set<MediaSession.Token> =
        notifications.filter { it.packageName == packageName }.mapNotNullTo(HashSet()) { sessionToken(it.notification) }

    /**
     * Presses the button in a media notification of the player, first of all in the one that belongs
     * to [token]; false when there is no such button.
     */
    fun press(context: Context, notifications: Array<out StatusBarNotification>, packageName: String, token: MediaSession.Token, isNext: Boolean): Boolean {
        val action = notifications
            .filter { it.packageName == packageName && sessionToken(it.notification) != null }
            .sortedByDescending { sessionToken(it.notification) == token }.asSequence()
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
