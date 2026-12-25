package com.lirix.app.transfer

import com.lirix.app.storage.LibraryMergePlan
import com.lirix.app.storage.LibrarySnapshot
import com.lirix.app.storage.isManualLyricsProvider

/** What the library holds now, for the first page of the transfer. */
data class LibrarySummary(val tracks: Int, val sessions: Int, val ownTexts: Int, val notes: Int, val translations: Int) {
    val isEmpty: Boolean get() = tracks == 0 && ownTexts == 0 && notes == 0

    companion object {
        fun of(data: LibrarySnapshot): LibrarySummary {
            val hidden = data.hiddenTracks.toHashSet()
            return LibrarySummary(
                data.tracks.count { it.trackKey !in hidden }, data.sessions.size,
                data.lyrics.count { isManualLyricsProvider(it.provider) },
                (data.tracks.filter { it.userNotes.isNotBlank() }.map { it.trackKey } +
                    data.lyrics.filter { !it.userNotes.isNullOrBlank() }.map { it.trackKey }).distinct().size,
                data.translations.map { it.trackKey }.distinct().size
            )
        }
    }
}

/** What a file adds to this library. */
data class LibraryChanges(val tracks: Int, val updated: Int, val sessions: Int, val texts: Int, val translations: Int, val rules: Int,
                          /** «Song — Artist» of texts edited differently on both sides. */
                          val conflicts: List<String>, val any: Boolean) {
    companion object {
        fun of(plan: LibraryMergePlan) = LibraryChanges(plan.newTracks, plan.updatedTracks, plan.newSessions, plan.newLyrics, plan.newTranslations,
            plan.newRules, plan.conflictTracks.map { if (it.artist.isBlank()) it.title else "${it.title} — ${it.artist}" }, plan.changesAnything)
    }
}

enum class LibraryTransferProblem {
    /** The file could not be opened, read or written. */
    UNAVAILABLE,
    NOT_LIRIX,
    DAMAGED,
    NEWER_VERSION,
    TOO_LARGE,
    /** The library itself did not take the change; nothing was written. */
    LIBRARY
}

sealed interface LibraryTransferStep {
    /** [saved] is the name of the file written just now, [problem] is why the last attempt failed. */
    data class Start(val summary: LibrarySummary? = null, val saved: String? = null, val problem: LibraryTransferProblem? = null) : LibraryTransferStep
    data class Working(val work: Work) : LibraryTransferStep
    data class Preview(val fromPhone: Boolean?, val exportedAt: Long, val changes: LibraryChanges, val takeFileTexts: Boolean = false) : LibraryTransferStep
    data class Done(val changes: LibraryChanges) : LibraryTransferStep

    enum class Work { SAVING, READING, ADDING }
}
