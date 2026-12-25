package com.lirix.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.lirix.app.feature.lyrics.LookupPhase
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.WordHighlightSettings
import com.lirix.app.ui.theme.LirixTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Word highlight in the real player and in Focus Mode. The song and its words are invented.
 * With the variable LIRIX_FRAMES set to a folder every frame is also written there as a PNG.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class WordKaraokeDeckUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val song = listOf("Город спит под мягким снегом", "Фонари считают шаги", "Я иду за тёплым светом", "Мимо сонной реки", "Ночь поёт едва слышно")
    private val lrc = song.mapIndexed { index, text ->
        var at = 0
        var ms = 0
        val words = text.split(' ').joinToString(" ") { word ->
            val sung = 120 + word.length * 65
            "$at@$ms-${ms + sung}".also { at += word.length + 1; ms += sung + 60 }
        }
        "[00:%02d.%02d]%s\n[re:words/1 %d %s]".format(2 + index * 3, 40, text, text.length, words)
    }.joinToString("\n")
    private val track = TrackEntity("demo", "Снежный город", "Выдуманная группа", sourcePackage = "test")
    private var position by mutableLongStateOf(0L)
    private var focus by mutableStateOf(false)

    @After fun restoreSwitch() = WordHighlightSettings.of(rule.activity).setEnabled(true)

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LirixTheme {
                NowPlayingPortraitDeck(
                    currentTrack = track,
                    lyricsCache = LyricsCacheEntity(track.trackKey, song.joinToString("\n"), lrc, null, null, "USER:TAP_SYNC"),
                    sourceCaption = "Демонстрация", unknownArtistLabel = "", selectedMode = NowPlayingMode.KARAOKE, onSelectMode = {},
                    isCompactPortrait = false, isFocusMode = focus, onToggleFocusMode = {}, isHideControlsForNotes = false,
                    isLoadingLyrics = false, lookupPhase = LookupPhase.Incomplete, onRetryLookup = {},
                    playbackClock = PlaybackUiClock(localPositionMs = position), isPlaying = true, isRemotePlaying = true,
                    hasSyncedLyrics = true, syncOffsetMs = 0, totalTrackDuration = 180_000, canSeek = true, textScaleFactor = 1f,
                    onTextScaleChange = {}, onSyncOffsetChange = {}, onResetSyncOffset = {}, onOpenTranslations = {}, isReducedMotion = false,
                    transposeSemitones = 0, onTransposeChange = {}, chordsScrollState = rememberScrollState(), notesInputText = "",
                    onNotesChange = {}, onSaveNotes = {}, notesDirty = false, onNotesFocusChange = {}, automaticTranslations = null,
                    showTranslationSettings = false, onDismissTranslationSettings = {}, translation = null, translationView = 0,
                    onTranslationViewChange = {}, onToggleTranslation = {}, romanizationDisplayMode = RomanizationDisplayMode.ORIGINAL_ONLY,
                    readingResults = emptyMap(), favoriteSaving = false, onToggleFavorite = {}, onBack = {}, onTrackInfo = {},
                    onStartTapSync = {}, onOpenTeachMode = {}, onSeekMediaRaw = {}, onPrevious = {}, onTogglePlayback = {}, onNext = {},
                    onConnect = {}, onShare = {}, overflow = {}
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
    }

    private fun frame(at: Long, name: String? = null, advanceMs: Long = 80): Bitmap {
        position = at
        rule.mainClock.advanceTimeBy(advanceMs)
        rule.waitForIdle()
        return rule.runOnIdle {
            val view = rule.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }.also { bitmap ->
            val folder = System.getenv("LIRIX_FRAMES")?.takeIf { it.isNotBlank() }
            if (folder != null && name != null) {
                File(folder).mkdirs()
                File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    @Test
    fun theFillMovesInThePlayerAndInFocusMode() {
        show()
        for (whole in listOf(false, true)) {
            focus = whole
            val name = if (whole) "focus" else "player"
            frame(2_400, advanceMs = 1_000)
            val early = frame(2_900, "$name-1", 600)
            val late = frame(4_300, "$name-2", 600)
            assertFalse("$name: nothing moved within one line", early.sameAs(late))
        }
        if (!System.getenv("LIRIX_FRAMES").isNullOrBlank()) {
            focus = false
            frame(0, advanceMs = 1_500)
            for (step in 0 until 110) frame(1_800L + step * 80, "video-%03d".format(step))
        }
    }

    @Test
    fun theSwitchTurnsItOff() {
        show()
        rule.runOnIdle { WordHighlightSettings.of(rule.activity).setEnabled(false) }
        frame(2_400, advanceMs = 1_000)
        val early = frame(2_900, "off-1", 600)
        // Compare below the seek bar's reach: only the lyrics matter here.
        val late = frame(3_000, "off-2", 600)
        val height = early.height / 2
        assertTrue(Bitmap.createBitmap(early, 0, early.height / 4, early.width, height / 2)
            .sameAs(Bitmap.createBitmap(late, 0, late.height / 4, late.width, height / 2)))
    }
}
