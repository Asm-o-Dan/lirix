package com.lirix.app.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lirix.app.desktop.library.DesktopLibraryRepository
import com.lirix.app.desktop.ui.replacing
import com.lirix.app.desktop.ui.theme.DesktopFonts
import com.lirix.app.desktop.ui.theme.buildDesktopThemePalette
import com.lirix.app.ingestion.LivePlaybackSnapshot
import com.lirix.app.ingestion.getSystemElapsedRealtimeMs
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LibrarySnapshot
import com.lirix.app.storage.ListeningSessionEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.transfer.LibraryChanges
import com.lirix.app.transfer.LibrarySummary
import com.lirix.app.transfer.LibraryTransferProblem
import com.lirix.app.transfer.LibraryTransferStep
import com.lirix.app.ui.components.LibraryTransferSheet
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LocalLirixColors
import com.lirix.app.ui.theme.LocalLirixTypography
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class DesktopLibraryTransferTest {
    private val wall = 1_700_000_000_000L

    /** The recorder keeps up to 15 seconds in memory; a file added meanwhile must neither lose nor double them. */
    @Test fun listeningGoesOnWhileAFileIsAdded() = runBlocking {
        val directory = Files.createTempDirectory("lirix-desktop-transfer").toFile()
        val db = Room.databaseBuilder<AppDatabase>(name = directory.resolve("db").absolutePath).setDriver(BundledSQLiteDriver()).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = DesktopLibraryRepository(db, scope)
            val playing = LivePlaybackSnapshot("player", "Song", "Band", isPlaying = true, basePositionMs = 0,
                lastPositionUpdateTimeMs = getSystemElapsedRealtimeMs(), durationMs = 180_000)
            val key = repo.keyFor(playing)
            (0L..5L).forEach { repo.record(playing, it * 1_000, wall + it * 1_000) }
            assertEquals("The file has what was not on the disk yet", 5_000L, repo.transferable.read().sessions.single().durationMs)
            repo.record(playing, 6_000, wall + 6_000)
            val file = LibrarySnapshot(
                tracks = listOf(TrackEntity(key, "Song", "Band", sourcePackage = "phone", playCount = 2, totalDurationMs = 120_000, userNotes = "С телефона")),
                sessions = listOf(1_000_000L, 2_000_000L).map { ListeningSessionEntity(trackKey = key, sourcePackage = "phone", startTimeMs = it, endTimeMs = it + 60_000, durationMs = 60_000) })
            assertEquals(2, repo.transferable.add(file, false).newSessions)
            repo.record(playing, 7_000, wall + 7_000)
            repo.record(playing, 8_000, wall + 8_000)
            repo.flush()
            val track = db.musicDao().getTrackByKey(key)!!
            assertEquals("С телефона", track.userNotes)
            assertEquals(3 to 128_000L, track.playCount to track.totalDurationMs)
            assertEquals(listOf(8_000L, 60_000L, 60_000L), db.musicDao().getAllSessions().map { it.durationMs }.sorted())
        } finally {
            scope.cancel(); db.close(); directory.deleteRecursively()
        }
        Unit
    }

    @Test fun anEarlierFileIsReplacedOnlyByACompleteOne() {
        val directory = Files.createTempDirectory("lirix-desktop-file").toFile()
        try {
            val file = directory.resolve("Lirix.lirix").apply { writeText("old") }
            val part = replacing(file)
            part.write("new".toByteArray())
            assertEquals("old", file.readText())
            part.close()
            assertEquals("new", file.readText())
            assertEquals("Nothing else is left behind", listOf(file), directory.listFiles()!!.toList())
            assertThrows(IOException::class.java) { replacing(directory.resolve("missing/Lirix.lirix")) }
        } finally { directory.deleteRecursively() }
    }

    /** Every page of the sheet is drawn at the width of a phone and of a window; the pictures land in build/transfer. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun everyPageIsDrawnInBothLanguages() {
        val previous = LirixStrings.currentLanguage
        val out = File("build/transfer").apply { mkdirs() }
        val summary = LibrarySummary(tracks = 1_284, sessions = 9_312, ownTexts = 46, notes = 23, translations = 118)
        val changes = LibraryChanges(tracks = 212, updated = 37, sessions = 3_480, texts = 164, translations = 29, rules = 0,
            conflicts = listOf("Тихий трамвай — Синий берег", "Окна на север — Марта Лис", "Последний лист — Восьмой этаж", "Маяк — Синий берег"), any = true)
        val pages = mapOf(
            "start" to LibraryTransferStep.Start(summary),
            "saved" to LibraryTransferStep.Start(summary, saved = "Lirix-2026-12-24.lirix"),
            "problem" to LibraryTransferStep.Start(summary, problem = LibraryTransferProblem.DAMAGED),
            "working" to LibraryTransferStep.Working(LibraryTransferStep.Work.READING),
            "preview" to LibraryTransferStep.Preview(true, wall, changes),
            "nothing" to LibraryTransferStep.Preview(false, wall, changes.copy(any = false)),
            "done" to LibraryTransferStep.Done(changes.copy(conflicts = emptyList())))
        try {
            for (language in InterfaceLanguage.entries) for (theme in listOf(AppThemeType.DEFAULT, AppThemeType.PAPER_INK)) for ((name, step) in pages) {
                LirixStrings.currentLanguage = language
                val palette = buildDesktopThemePalette(theme)
                val scene = ImageComposeScene(720, 1560, Density(2f)) {
                    CompositionLocalProvider(LocalLirixColors provides palette.tokens, LocalLirixTypography provides DesktopFonts.createPrompterTypography()) {
                        MaterialTheme(colorScheme = palette.material) {
                            Surface(color = palette.tokens.appBackground) {
                                LibraryTransferSheet(step, {}, {}, {}, {}, {}, {}, {})
                            }
                        }
                    }
                }
                try {
                    repeat(30) { scene.render(it * 16_000_000L) }
                    val bytes = scene.render(600_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                    assertTrue("$name is not empty", bytes.size > 8_000)
                    File(out, "$name-${language.code}-${theme.name.lowercase()}.png").writeBytes(bytes)
                } finally { scene.close() }
            }
        } finally { LirixStrings.currentLanguage = previous }
    }
}
