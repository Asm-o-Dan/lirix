package com.lirix.app.transfer

import androidx.room.Room
import androidx.room.execSQL
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lirix.app.analytics.ListeningInterval
import com.lirix.app.analytics.ListeningIntervals
import com.lirix.app.storage.*
import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import com.lirix.app.storage.blacklist.BlacklistRuleType
import com.lirix.app.translations.SongTranslation
import com.lirix.app.translations.SongTranslationEntity
import com.lirix.app.translations.TranslationBlock
import com.lirix.app.translations.TranslationDocuments
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

/** Moving the library between devices on real databases and real files. All songs and words are invented. */
class LibraryTransferTest {
    private val folder: File = Files.createTempDirectory("lirix-transfer").toFile()
    private val databases = mutableListOf<AppDatabase>()

    @After fun tearDown() { databases.forEach { it.close() }; folder.deleteRecursively() }

    private fun device(name: String): AppDatabase = Room.databaseBuilder<AppDatabase>(name = File(folder, "$name.db").absolutePath)
        .setDriver(BundledSQLiteDriver()).build().also { databases += it }

    private class Device(val db: AppDatabase, var hidden: Set<String> = emptySet()) : TransferableLibrary {
        override suspend fun read() = LibraryArchives.snapshot(db).copy(hiddenTracks = hidden.toList())
        override suspend fun add(incoming: LibrarySnapshot, takeFileTexts: Boolean) =
            LibraryArchives.merge(db, incoming, takeFileTexts).also { hidden = hidden + it.data.hiddenTracks }
    }

    private fun track(key: String, plays: Int = 1, notes: String = "", art: String? = null, listened: Long = plays * 60_000L) =
        TrackEntity(key, "Песня $key", "Группа", sourcePackage = "player", playCount = plays, totalDurationMs = listened,
            firstPlayedAt = 1_000, lastPlayedAt = 2_000, userNotes = notes, albumArtUri = art)

    private fun play(key: String, start: Long, player: String = "player") = ListeningSessionEntity(trackKey = key, sourcePackage = player, startTimeMs = start,
        endTimeMs = start + 60_000, durationMs = 60_000, isCompleted = true, listeningIntervalsJson = ListeningIntervals.encode(listOf(ListeningInterval(start, start + 60_000))))

    private fun words(key: String, plain: String?, provider: String = "USER:EDIT", synced: String? = null, chords: String? = null, at: Long = 10) =
        LyricsCacheEntity(key, plain, synced, chords, null, provider, at)

    private fun translation(key: String, line: String, at: Long) = SongTranslationEntity(key, "ru", "https://example.test/$key",
        TranslationDocuments.encode(SongTranslation("https://example.test/$key", "Song", "Band", "Песня", "Автор", listOf(TranslationBlock("Line", line)))), at)

    private suspend fun AppDatabase.fill(vararg tracks: TrackEntity) = tracks.forEach { musicDao().insertOrUpdateTrack(it) }
    private suspend fun AppDatabase.plays(key: String, count: Int, from: Long, player: String = "player") =
        repeat(count) { musicDao().insertSession(play(key, from + it * 100_000L, player)) }

    private suspend fun fileOf(device: Device, origin: String = LibraryFiles.PHONE): ByteArray =
        ByteArrayOutputStream().also { LibraryFiles.write(device.read(), origin, it, at = 1_766_600_000_000) }.toByteArray()

    private suspend fun richPhone(): Device {
        val db = device("phone")
        db.fill(track("a", plays = 3, notes = "Каподастр на втором", art = "https://covers.test/a.jpg").copy(isFavorite = true, favoriteUserSetAt = 500),
            track("b", plays = 5, art = "/data/user/0/com.lirix.app/files/album_art/b.jpg"), track("c"))
        db.plays("a", 4, 10_000_000) // resumed once: four sessions make three plays
        db.plays("b", 5, 20_000_000)
        db.musicDao().insertSession(play("b", 20_000_000)) // the same identity twice, as old builds left it
        db.musicDao().insertSession(play("c", 30_000_000).copy(endTimeMs = 29_000_000, listeningIntervalsJson = "")) // the clock went back
        db.lyricsDao().saveLyrics(words("a", "Мои слова", chords = "Am C", synced = "[00:01.00]Мои слова"))
        db.musicDao().updateLyrics("a", "Мои слова", "[00:01.00]Мои слова")
        db.lyricsDao().saveLyrics(words("b", "Найденные слова", provider = "builtin:lrclib"))
        db.lyricsDao().saveLyrics(words("c", null, provider = "NONE"))
        db.lyricsDao().saveRule(CustomLyricsRuleEntity("mine", "example.test", "Мой сайт", "{}"))
        db.lyricsDao().saveRule(CustomLyricsRuleEntity("builtin", "other.test", "Встроенный", "{}", isBuiltIn = true))
        db.lyricsDao().insertRejection(LyricsRejectionEntity("b", "builtin:amdm", 7))
        db.blacklistDao().insertRule(BlacklistRuleEntity("podcast", BlacklistRuleType.ARTIST, "Подкаст"))
        db.songTranslationDao().save(translation("a", "Строка", 100))
        db.trackMetadataDao().save(TrackMetadataEntity.applyManualGenre(null, "a", "Post-Punk", now = 50)!!)
        db.achievementDao().insertOrUpdate(AchievementEntity("FIRST_TRACK", "Первая", "", "", isUnlocked = true, unlockedAt = 5, currentProgress = 1))
        return Device(db, hidden = setOf("c"))
    }

    @Test fun ownCopyChangesNothing() = runBlocking {
        val phone = richPhone()
        val before = phone.read()
        val archive = LibraryFiles.read(ByteArrayInputStream(fileOf(phone)))
        val plan = phone.add(archive.data, false)
        assertFalse("Nothing to add: $plan", plan.changesAnything)
        assertEquals(listOf(0, 0, 0, 0, 0, 0), listOf(plan.newTracks, plan.updatedTracks, plan.newSessions, plan.newLyrics, plan.newTranslations, plan.newRules))
        assertEquals(before, phone.read())
    }

    @Test fun aNewDeviceGetsEverythingExceptWhatOnlyTheOldOneCanUse() = runBlocking {
        val phone = richPhone()
        val computer = Device(device("computer"))
        val archive = LibraryFiles.read(ByteArrayInputStream(fileOf(phone)))
        val plan = computer.add(archive.data, false)
        assertEquals("The removed song is not announced", 2, plan.newTracks)
        val tracks = computer.db.musicDao().getAllTracks().associateBy { it.trackKey }
        val original = phone.db.musicDao().getTrackByKey("a")
        assertEquals("Notes, choice, counters, words and web cover", original, tracks["a"])
        assertNull("A picture on the disk of the phone is not a cover here", tracks["b"]!!.albumArtUri)
        assertEquals("The text left out of the song row comes back from the saved lyrics", "Найденные слова", tracks["b"]!!.plainLyrics)
        assertEquals("Am C", computer.db.lyricsDao().getLyrics("a")!!.chordsAmDm)
        assertNull("A failed search is not a result", computer.db.lyricsDao().getLyrics("c"))
        assertEquals(listOf("mine"), computer.db.lyricsDao().getAllRules().map { it.id })
        assertEquals(phone.db.lyricsDao().getAllTranslations(), computer.db.lyricsDao().getAllTranslations())
        assertEquals(phone.db.trackMetadataDao().getAll(), computer.db.trackMetadataDao().getAll())
        assertEquals(listOf("podcast"), computer.db.blacklistDao().getAllRules().map { it.id })
        assertEquals(1, computer.db.lyricsDao().getAllRejections().size)
        assertTrue(computer.db.achievementDao().getAchievement("FIRST_TRACK")!!.isUnlocked)
        assertEquals("Removed there, removed here", setOf("c"), computer.hidden)
        assertEquals("Ten plays, the repeated one counts once", 10, computer.db.musicDao().getAllSessions().size)
        assertFalse(computer.add(archive.data, false).changesAnything)
    }

    @Test fun twoDevicesAddUpAndAgreeInTheEnd() = runBlocking {
        val phone = Device(device("one")); val computer = Device(device("two"))
        phone.db.fill(track("a", plays = 10, notes = "с телефона")); phone.db.plays("a", 10, 1_000_000)
        computer.db.fill(track("a", plays = 7, notes = "с компьютера")); computer.db.plays("a", 7, 90_000_000, "windows")
        computer.add(LibraryFiles.read(ByteArrayInputStream(fileOf(phone))).data, false)
        val there = computer.db.musicDao().getTrackByKey("a")!!
        assertEquals(17, there.playCount)
        assertEquals(17 * 60_000L, there.totalDurationMs)
        assertTrue(there.userNotes.contains("с телефона") && there.userNotes.contains("с компьютера"))
        phone.add(LibraryFiles.read(ByteArrayInputStream(fileOf(computer, LibraryFiles.COMPUTER))).data, false)
        val here = phone.db.musicDao().getTrackByKey("a")!!
        assertEquals(17 to 17 * 60_000L, here.playCount to here.totalDurationMs)
        assertEquals(17, phone.db.musicDao().getAllSessions().size)
        computer.add(LibraryFiles.read(ByteArrayInputStream(fileOf(phone))).data, false)
        assertEquals("The third exchange adds nothing", 17, computer.db.musicDao().getTrackByKey("a")!!.playCount)
        assertEquals(17, computer.db.musicDao().getAllSessions().size)
    }

    @Test fun onlyOneFieldWrittenTwiceIsADispute() = runBlocking {
        // The app keeps the chosen words in the song row as well.
        val here = LibrarySnapshot(tracks = listOf(track("a").copy(plainLyrics = "Слова отсюда"), track("b"), track("c")), lyrics = listOf(
            words("a", "Слова отсюда"), words("b", "Слова"), words("c", null, provider = "USER:EDIT")))
        val file = LibrarySnapshot(tracks = listOf(track("a"), track("b"), track("c")), lyrics = listOf(
            words("a", "Слова из файла"), words("b", null, chords = "Em G"), words("c", "Удалённые здесь слова")))
        val mine = LibraryArchives.plan(here, file)
        assertEquals(listOf("a"), mine.conflictTracks.map { it.trackKey })
        fun LibraryMergePlan.row(key: String) = data.lyrics.single { it.trackKey == key }
        assertEquals("Слова отсюда", mine.row("a").plainLyrics)
        assertEquals("Слова отсюда", mine.data.tracks.single { it.trackKey == "a" }.plainLyrics)
        assertEquals("Different fields complete each other", "Слова" to "Em G", mine.row("b").run { plainLyrics to chordsAmDm })
        assertNull("A text removed on purpose does not come back", mine.row("c").plainLyrics)
        val theirs = LibraryArchives.plan(here, file, preferIncomingLyrics = true)
        assertEquals("Слова из файла", theirs.row("a").plainLyrics)
        assertEquals("Слова из файла", theirs.data.tracks.single { it.trackKey == "a" }.plainLyrics)
    }

    @Test fun foundTextNeverReplacesOwnOneAndAFailedSearchIsFilled() {
        val here = LibrarySnapshot(tracks = listOf(track("a"), track("b")), lyrics = listOf(words("a", "Моё", at = 1), words("b", null, provider = "NONE", at = 99)))
        val file = LibrarySnapshot(tracks = listOf(track("a"), track("b")), lyrics = listOf(
            words("a", "Чужое", provider = "builtin:lrclib", at = 50), words("b", "Нашлось", provider = "builtin:lrclib", at = 5)))
        val plan = LibraryArchives.plan(here, file, preferIncomingLyrics = true)
        assertEquals("Моё", plan.data.lyrics.single { it.trackKey == "a" }.plainLyrics)
        assertEquals("builtin:lrclib" to "Нашлось", plan.data.lyrics.single { it.trackKey == "b" }.run { provider to plainLyrics })
        assertEquals(0 to 1, plan.lyricConflicts to plan.newLyrics)
    }

    @Test fun timesOfAnotherTextNeverHideTheChosenWords() {
        val timed = "[00:01.00]Чужое"
        val library = listOf(track("a"), track("b"), track("c"), track("d"))
        val here = LibrarySnapshot(tracks = library.map { if (it.trackKey == "a") it.copy(plainLyrics = "Моё") else it }, lyrics = listOf(
            words("a", "Моё"), words("b", "Строка раз\n\nСтрока два"), words("c", "Найдено", provider = "builtin:text", at = 90), words("d", "", chords = "Am")))
        val file = LibrarySnapshot(tracks = library, lyrics = listOf(
            words("a", "Чужое", provider = "builtin:lrclib", synced = timed),
            words("b", null, synced = "[00:01.00]Строка раз\n[00:02.00]Строка два"),
            words("c", "Чужое", provider = "builtin:lrclib", synced = timed), words("d", "Чужое", provider = "builtin:lrclib", synced = timed)))
        val plan = LibraryArchives.plan(here, file)
        fun row(key: String) = plan.data.lyrics.single { it.trackKey == key }.run { plainLyrics to syncedLyricsLrc }
        assertEquals("Own words stay without somebody else's times", "Моё" to null, row("a"))
        assertNull(plan.data.tracks.single { it.trackKey == "a" }.syncedLyrics)
        assertEquals("The same words get their times", "[00:01.00]Строка раз\n[00:02.00]Строка два", row("b").second)
        assertEquals("Of two found texts the timed one is taken whole", "Чужое" to timed, row("c"))
        assertEquals("Words removed on purpose do not come back next to own chords", "" to null, row("d"))
        assertEquals(0, plan.lyricConflicts)
        val other = LibraryArchives.plan(here, LibrarySnapshot(tracks = library, lyrics = listOf(words("a", null, synced = timed))))
        assertEquals("Own words against own timed words is a dispute", listOf("a"), other.conflictTracks.map { it.trackKey })
    }

    @Test fun aRejectedTextDoesNotComeBack() {
        val here = LibrarySnapshot(tracks = listOf(track("a"), track("b")), rejections = listOf(LyricsRejectionEntity("a", "builtin:lrclib", 5)))
        val file = LibrarySnapshot(tracks = listOf(track("a"), track("b")), lyrics = listOf(
            words("a", "Не та песня", provider = "builtin:lrclib"), words("b", "Та песня", provider = "builtin:lrclib")))
        val plan = LibraryArchives.plan(here, file)
        assertEquals(listOf("b"), plan.data.lyrics.map { it.trackKey })
        assertNull(plan.data.tracks.single { it.trackKey == "a" }.plainLyrics)
    }

    @Test fun aSongOnShowHereStaysOnShow() {
        val plan = LibraryArchives.plan(LibrarySnapshot(tracks = listOf(track("a"))),
            LibrarySnapshot(tracks = listOf(track("a"), track("b")), hiddenTracks = listOf("a", "b")))
        assertEquals(listOf("b"), plan.data.hiddenTracks)
        assertEquals("A song that arrives removed is not announced as new", 0, plan.newTracks)
    }

    @Test fun halfOfAFileIsNeverAdded() = runBlocking {
        val phone = richPhone()
        val computer = Device(device("full"))
        computer.db.fill(track("a", notes = "как было"))
        val before = computer.read()
        computer.db.useWriterConnection { it.execSQL("CREATE TRIGGER broken BEFORE INSERT ON song_translations BEGIN SELECT RAISE(ABORT, 'disk full'); END") }
        val transfer = LibraryTransfer(computer, LibraryFiles.COMPUTER)
        val bytes = fileOf(phone)
        transfer.open { ByteArrayInputStream(bytes) }
        transfer.add()
        assertEquals(LibraryTransferProblem.LIBRARY, (transfer.step.value as LibraryTransferStep.Start).problem)
        assertEquals("Everything written before the failure is undone", before, computer.read())
    }

    @Test fun theStepsOfTheScreen() = runBlocking {
        val phone = richPhone()
        val file = File(folder, LibraryFiles.fileName(1_766_600_000_000, java.time.ZoneOffset.UTC))
        assertEquals("Lirix-2025-12-24.lirix", file.name)
        val saving = LibraryTransfer(phone, LibraryFiles.PHONE)
        saving.refresh()
        assertEquals(LibrarySummary(tracks = 2, sessions = 11, ownTexts = 1, notes = 1, translations = 1), (saving.step.value as LibraryTransferStep.Start).summary)
        assertTrue(saving.save(file.name) { file.outputStream() })
        assertEquals(file.name, (saving.step.value as LibraryTransferStep.Start).saved)
        assertFalse(saving.save("x") { null })
        assertEquals(LibraryTransferProblem.UNAVAILABLE, (saving.step.value as LibraryTransferStep.Start).problem)

        val computer = Device(device("computer"))
        computer.db.fill(track("a")); computer.db.lyricsDao().saveLyrics(words("a", "Слова отсюда"))
        val loading = LibraryTransfer(computer, LibraryFiles.COMPUTER)
        loading.open { file.inputStream() }
        val preview = loading.step.value as LibraryTransferStep.Preview
        assertEquals(true, preview.fromPhone)
        assertEquals(listOf("Песня a — Группа"), preview.changes.conflicts)
        assertEquals("Nothing is written before the user agrees", 1, computer.db.musicDao().getAllTracks().size)
        loading.takeFileTexts(true)
        loading.add()
        assertTrue(loading.step.value is LibraryTransferStep.Done)
        assertEquals("Мои слова", computer.db.lyricsDao().getLyrics("a")!!.plainLyrics)
        loading.forget()
        assertEquals(LibraryTransferStep.Start(), loading.step.value)
        loading.open { file.inputStream() }
        assertFalse("The same file again has nothing new", (loading.step.value as LibraryTransferStep.Preview).changes.any)
    }

    private fun problemOf(bytes: ByteArray) = problemOf(ByteArrayInputStream(bytes))
    private fun problemOf(input: InputStream) = assertThrows(LibraryFileException::class.java) { LibraryFiles.read(input) }.problem
    private fun zipped(text: String) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    @Test fun wrongFilesAreNamedForWhatTheyAre() = runBlocking {
        val good = fileOf(richPhone())
        assertEquals(LibraryTransferProblem.DAMAGED, problemOf(good.copyOf(good.size / 2)))
        assertEquals(LibraryTransferProblem.NOT_LIRIX, problemOf(ByteArray(0)))
        assertEquals(LibraryTransferProblem.NOT_LIRIX, problemOf(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)))
        assertEquals(LibraryTransferProblem.NOT_LIRIX, problemOf("{\"hello\":1}".toByteArray()))
        assertEquals(LibraryTransferProblem.NOT_LIRIX, problemOf(zipped("[1,2]")))
        val plain = LibraryArchives.encode(LibrarySnapshot(tracks = listOf(track("a", notes = "Заметка"))), "android")
        assertEquals("Files of the first builds open", "Заметка", LibraryFiles.read(plain.byteInputStream()).data.tracks.single().userNotes)
        assertEquals(LibraryTransferProblem.DAMAGED, problemOf(plain.replace("Заметка", "Подмена").toByteArray()))
        assertEquals(LibraryTransferProblem.NEWER_VERSION, problemOf(zipped(plain.replace("\"version\":2", "\"version\":9"))))
    }

    @Test fun aFileThatUnpacksWithoutEndIsStopped() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { zip -> val spaces = ByteArray(1 shl 20) { ' '.code.toByte() }; repeat(300) { zip.write(spaces) } }
        assertEquals(LibraryTransferProblem.TOO_LARGE, problemOf(out.toByteArray()))
    }

    @Test fun aLibraryOfThousandsOfSongsFitsAndIsAddedQuickly() = runBlocking {
        val lines = (1..40).joinToString("\n") { "[00:%02d.00]Строка номер %d этой придуманной песни".format(it, it) }
        val big = LibrarySnapshot(tracks = (1..3_000).map { track("k$it").copy(syncedLyrics = "$lines $it") },
            sessions = (1..20_000).map { play("k${it % 3_000 + 1}", it * 100_000L) }, lyrics = (1..3_000).map { words("k$it", null, "builtin:lrclib", synced = "$lines $it") })
        val out = ByteArrayOutputStream()
        LibraryFiles.write(big, LibraryFiles.PHONE, out)
        println("3000 songs, 20000 plays: ${out.size() / 1024} KB")
        val target = Device(device("big"))
        val started = System.nanoTime()
        val plan = target.add(LibraryFiles.read(ByteArrayInputStream(out.toByteArray())).data, false)
        println("added in ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(3_000 to 20_000, plan.newTracks to plan.newSessions)
        assertEquals(20_000, target.db.musicDao().getAllSessions().size)
        assertEquals("$lines 7", target.db.musicDao().getTrackByKey("k7")!!.syncedLyrics)
    }
}
