package com.lirix.app.desktop

import com.lirix.app.desktop.translations.DesktopTranslationRuntime
import com.lirix.app.translations.MachineTranslationRequest
import com.lirix.app.translations.MachineTranslationResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Downloads real packs (about 80 MB) and translates invented lines: LIRIX_LANGUAGE_PACKS_LIVE=1. */
class LanguagePacksLiveTest {
    @Test fun songsAreTranslatedWithDownloadedPacks() = runBlocking {
        assumeTrue(System.getenv("LIRIX_LANGUAGE_PACKS_LIVE") == "1")
        val root = Files.createTempDirectory("lirix-packs").toFile()
        try {
            val songs = listOf(
                Triple("en", "ru", "The river keeps a lantern\n\nTell me why you never say my name\nNOBODY TOLD THE MORNING"),
                Triple("ja", "ru", "夜を歩く人のために\n川は灯りをともしている\nBaby, dance with me tonight"),
                Triple("ru", "en", "Река хранит фонарь\nСкажи мне, почему ты молчишь")
            )
            for ((source, target, text) in songs) {
                val service = DesktopTranslationRuntime.create(root)
                val started = System.nanoTime()
                val result = service.translate(MachineTranslationRequest("Invented song", "Nobody", text, target)) as MachineTranslationResult.Translated
                println("Language packs live: $source-$target in ${(System.nanoTime() - started) / 1_000_000} ms, ${service.storedBytes() / 1_000_000} MB stored")
                result.document.blocks.forEach { println("  ${it.original} => ${it.translated}") }
                assertEquals(source, result.sourceLanguage)
                assertEquals(text.lines(), result.document.blocks.map { it.original })
                result.document.blocks.filter { it.original.isNotBlank() }.forEach { block ->
                    assertNotEquals(block.original, block.translated)
                    assertEquals(target == "ru", block.translated.any { it in 'а'..'я' })
                }
            }
            DesktopTranslationRuntime.create(root).clearStorage()
            assertFalse(File(root, "language-packs").exists())
        } finally { root.deleteRecursively() }
    }
}
