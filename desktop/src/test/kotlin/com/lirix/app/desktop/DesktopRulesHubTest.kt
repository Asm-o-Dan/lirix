package com.lirix.app.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lirix.app.desktop.hub.DesktopHubCatalog
import com.lirix.app.desktop.hub.DesktopRulesHubController
import com.lirix.app.desktop.hub.DesktopRulesHubWatermarkStore
import com.lirix.app.desktop.library.DesktopLibraryRepository
import com.lirix.app.desktop.lyrics.DesktopLyricsService
import com.lirix.app.desktop.ui.DesktopRulesHubContent
import com.lirix.app.desktop.ui.theme.DesktopFonts
import com.lirix.app.desktop.ui.theme.buildDesktopThemePalette
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.SharedRulesHubInstaller
import com.lirix.app.feature.lyrics.SiteRuleEngine
import com.lirix.app.rules.HubError
import com.lirix.app.rules.HubResponse
import com.lirix.app.rules.HubTransport
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.blacklist.BlacklistMatchMode
import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import com.lirix.app.storage.blacklist.BlacklistRuleType
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LocalLirixColors
import com.lirix.app.ui.theme.LocalLirixTypography
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * LRX-05 / HUB-DESKTOP Slice 2:
 * Tests Desktop Rules Hub watermark rollback protection, end-to-end signed catalog install
 * (DRAFT -> 3-song library probe check -> ACTIVE / SYNCED execution in DesktopLyricsService),
 * user-edit preservation, malicious bundle rejection, and Compose UI rendering/interactions.
 */
@OptIn(ExperimentalComposeUiApi::class)
class DesktopRulesHubTest {
    private lateinit var tempDir: File
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var keyPair: KeyPair
    private var previousLanguage = InterfaceLanguage.RU

    @Before
    fun setUp() {
        previousLanguage = LirixStrings.currentLanguage
        LirixStrings.currentLanguage = InterfaceLanguage.RU
        tempDir = Files.createTempDirectory("lirix-desktop-hub-test").toFile()
        db = Room.databaseBuilder<AppDatabase>(File(tempDir, "lirix.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    }

    @After
    fun tearDown() {
        LirixStrings.currentLanguage = previousLanguage
        scope.cancel()
        db.close()
        tempDir.deleteRecursively()
    }

    private fun sign(body: ByteArray): ByteArray = Base64.getEncoder().encode(
        Signature.getInstance("SHA256withECDSA").run { initSign(keyPair.private); update(body); sign() }
    )

    private fun signedCatalogClient(
        generatedAt: Long,
        rulesJson: List<String>,
        filesByPath: Map<String, ByteArray>,
        watermarkStore: DesktopRulesHubWatermarkStore = DesktopRulesHubWatermarkStore(MemoryPreferences())
    ): RulesHubClient {
        val indexBytes = """{"schemaVersion":1,"generatedAt":$generatedAt,"rules":[${rulesJson.joinToString(",")}]}""".toByteArray(Charsets.UTF_8)
        val sigBytes = sign(indexBytes)
        val transport = HubTransport { url, _ ->
            when {
                url.endsWith("/index.json") -> HubResponse.Body(indexBytes, url)
                url.endsWith("/index.json.sig") -> HubResponse.Body(sigBytes, url)
                else -> {
                    val path = url.removePrefix(RulesHubClient.BASE_URL)
                    filesByPath[path]?.let { HubResponse.Body(it, url) } ?: HubResponse.HttpError(404)
                }
            }
        }
        return RulesHubClient(
            transport = transport,
            trustedKeys = listOf(keyPair.public),
            appVersionCode = DesktopRulesHubController.APP_VERSION_CODE,
            watermarkStore = watermarkStore
        )
    }

    private fun validSyncedBundle(domain: String = "lrc.example.org", selector: String = "pre.lrc"): ByteArray = """
        {
          "schemaVersion": 2,
          "mode": "SYNCED",
          "name": "LRC Example",
          "domain": "$domain",
          "contentSelector": "$selector",
          "stripSelectors": [".ad"],
          "searchUrlTemplate": "https://$domain/search?q={query}",
          "searchResultSelector": "a.hit"
        }
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private fun validLyricsBundle(domain: String = "lyrics.example.org"): ByteArray = """
        {
          "schemaVersion": 2,
          "mode": "LYRICS",
          "name": "Lyrics Example",
          "domain": "$domain",
          "contentSelector": "div.lyrics",
          "stripSelectors": [".ad"],
          "searchUrlTemplate": "https://$domain/search?q={query}",
          "searchResultSelector": "a.hit"
        }
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private fun indexEntryJson(
        domain: String,
        mode: String,
        name: String,
        version: Int,
        bytes: ByteArray,
        minAppVersionCode: Int = 22
    ): String = """
        {
          "hubId": "$domain/$mode",
          "domain": "$domain",
          "mode": "$mode",
          "name": "$name",
          "version": $version,
          "minAppVersionCode": $minAppVersionCode,
          "path": "rules/$domain/$mode.json",
          "sha256": "${RulesHubClient.sha256Hex(bytes)}",
          "language": ["en"]
        }
    """.trimIndent()

    @Test
    fun watermark_store_persists_monotonically_and_blocks_catalog_rollback() = runBlocking {
        val prefs = MemoryPreferences()
        val store = DesktopRulesHubWatermarkStore(prefs)
        assertEquals(0L, store.lastAcceptedGeneratedAt())

        val firstController = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = signedCatalogClient(1_800_000_000_000L, emptyList(), emptyMap(), store)
        )
        firstController.loadOnce()
        val ready = withTimeout(5_000) { firstController.catalog.first { it !is DesktopHubCatalog.Loading } }
        assertTrue("Expected Ready, got $ready", ready is DesktopHubCatalog.Ready)
        assertEquals(1_800_000_000_000L, DesktopRulesHubWatermarkStore(prefs).lastAcceptedGeneratedAt())

        // Lowering attempts are ignored
        store.recordAcceptedGeneratedAt(1_700_000_000_000L)
        store.recordAcceptedGeneratedAt(0L)
        assertEquals(1_800_000_000_000L, store.lastAcceptedGeneratedAt())

        // Replayed older signed catalog is rejected with StaleIndex
        val rollbackController = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = signedCatalogClient(1_700_000_000_000L, emptyList(), emptyMap(), DesktopRulesHubWatermarkStore(prefs))
        )
        rollbackController.loadOnce()
        val failed = withTimeout(5_000) { rollbackController.catalog.first { it !is DesktopHubCatalog.Loading } }
        assertEquals(
            DesktopHubCatalog.Failed(HubError.StaleIndex(1_700_000_000_000L, 1_800_000_000_000L)),
            failed
        )
    }

    @Test
    fun controller_installs_signed_synced_rule_skips_blacklist_and_protects_user_edits() = runBlocking {
        val knownPlain = (1..9).joinToString("\n") { "Grey water folding line $it under skies" }
        val expectedLrc = (1..9).joinToString("\n") { "[00:${"%02d".format(it * 5)}.00]Grey water folding line $it under skies" }
        db.musicDao().insertOrUpdateTrack(
            TrackEntity(trackKey = "k_rain", title = "Rain", artist = "Echo Lane", sourcePackage = "desktop", plainLyrics = knownPlain, lastPlayedAt = 200L)
        )
        db.musicDao().insertOrUpdateTrack(
            TrackEntity(trackKey = "k_blocked", title = "Secret Voice", artist = "Private Chat", sourcePackage = "desktop", lastPlayedAt = 300L)
        )
        db.blacklistDao().insertRule(
            BlacklistRuleEntity("bl1", BlacklistRuleType.ARTIST, "Private Chat", BlacklistMatchMode.CONTAINS_IGNORE_CASE)
        )

        val bundleV1 = validSyncedBundle()
        val bundleV2 = validSyncedBundle(selector = "pre.lrc-v2")
        val path = "rules/lrc.example.org/SYNCED.json"
        val queriedUrls = mutableListOf<String>()
        val ruleFetcher = RuleFetcher { url, _ ->
            queriedUrls += url
            when {
                url.startsWith("https://lrc.example.org/search?q=") ->
                    RuleFetchResult.Body("""<html><body><a class="hit" href="https://lrc.example.org/rain">Echo Lane - Rain</a></body></html>""", url)
                url == "https://lrc.example.org/rain" ->
                    RuleFetchResult.Body("""<html><body><pre class="lrc">$expectedLrc</pre></body></html>""", url)
                else -> RuleFetchResult.HttpError(url, 404)
            }
        }

        val controller = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = signedCatalogClient(
                1_800_000_000_000L,
                listOf(indexEntryJson("lrc.example.org", "SYNCED", "LRC Example", 1, bundleV1)),
                mapOf(path to bundleV1)
            ),
            runRule = { rule, track -> SiteRuleEngine(rule, fetcher = ruleFetcher).resolve(track, allowDraft = true) }
        )

        controller.loadOnce()
        val ready = withTimeout(5_000) { controller.catalog.first { it is DesktopHubCatalog.Ready } as DesktopHubCatalog.Ready }
        val entry = ready.index.entries.single()

        controller.install(entry)
        withTimeout(5_000) { controller.feedback.first { it != null } }

        val stored = db.lyricsDao().getRuleById(SharedRulesHubInstaller.ruleId(entry.hubId))
        assertNotNull(stored)
        assertTrue(stored!!.isEnabled)
        assertFalse(SharedRulesHubInstaller.isDraft(stored))
        assertFalse("Blacklisted track must never be queried", queriedUrls.any { it.contains("Private") })

        // Verify the installed hub SYNCED rule executes end-to-end in DesktopLyricsService!
        val repo = DesktopLibraryRepository(db, scope)
        val service = DesktopLyricsService(
            scope = scope,
            repository = repo,
            cacheDirectory = File(tempDir, "cache"),
            automaticLookup = { _, _, _, _, _ -> error("Built-in lookup must not run when hub rule matches") },
            ruleFetcher = ruleFetcher
        )
        service.onTrackChanged(rawTitle = "Rain", rawArtist = "Echo Lane")
        val lyricsState = withTimeout(5_000) { service.lyricsState.first { !it.isLoading && it.hasLyrics } }
        assertEquals("rule:${stored.id}", lyricsState.source)
        assertEquals(9, lyricsState.lrcLines.size)

        // User edits selector -> subsequent v2 update must NOT overwrite it (AGENTS 7.1)
        val root = Json.parseToJsonElement(stored.ruleJson).jsonObject
        val editedContent = JsonObject(root["content"]!!.jsonObject + ("contentSelector" to JsonPrimitive("pre.my-custom")))
        val edited = stored.copy(ruleJson = JsonObject(root + ("content" to editedContent)).toString())
        db.lyricsDao().saveRule(edited)

        val controllerV2 = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = signedCatalogClient(
                1_800_000_001_000L,
                listOf(indexEntryJson("lrc.example.org", "SYNCED", "LRC Example", 2, bundleV2)),
                mapOf(path to bundleV2)
            ),
            runRule = { rule, track -> SiteRuleEngine(rule, fetcher = ruleFetcher).resolve(track, allowDraft = true) }
        )
        controllerV2.loadOnce()
        val readyV2 = withTimeout(5_000) { controllerV2.catalog.first { it is DesktopHubCatalog.Ready } as DesktopHubCatalog.Ready }
        controllerV2.install(readyV2.index.entries.single())
        val msg = withTimeout(5_000) { controllerV2.feedback.first { it != null } }
        assertTrue("Expected changed-by-user message, got: $msg", msg!!.contains("меняли"))
        assertEquals(edited, db.lyricsDao().getRuleById(stored.id))
    }

    @Test
    fun controller_rejects_malicious_bundle_from_signed_catalog_and_stores_nothing() = runBlocking {
        val maliciousBundle = """
            {
              "schemaVersion": 2,
              "mode": "LYRICS",
              "name": "Evil Rule",
              "domain": "lyrics.example.org",
              "contentSelector": "div.lyrics",
              "searchUrlTemplate": "http://lyrics.example.org/search?q={query}",
              "headers": { "Cookie": "sid=1" }
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val path = "rules/lyrics.example.org/LYRICS.json"
        val controller = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = signedCatalogClient(
                1_800_000_000_000L,
                listOf(indexEntryJson("lyrics.example.org", "LYRICS", "Evil Rule", 1, maliciousBundle)),
                mapOf(path to maliciousBundle)
            )
        )
        controller.loadOnce()
        val ready = withTimeout(5_000) { controller.catalog.first { it is DesktopHubCatalog.Ready } as DesktopHubCatalog.Ready }
        controller.install(ready.index.entries.single())
        val msg = withTimeout(5_000) { controller.feedback.first { it != null } }
        assertTrue("Expected refusal feedback, got: $msg", msg!!.contains("отклонено"))
        assertNull(db.lyricsDao().getRuleById(SharedRulesHubInstaller.ruleId("lyrics.example.org/LYRICS")))
    }

    @Test
    fun desktop_rules_hub_ui_renders_filters_installs_and_confirms_nothing_found_in_compose_scene() = runBlocking {
        val syncedBundle = validSyncedBundle()
        val lyricsBundle = validLyricsBundle()
        val entries = listOf(
            indexEntryJson("lrc.example.org", "SYNCED", "LRC Example", 1, syncedBundle),
            indexEntryJson("lyrics.example.org", "LYRICS", "Lyrics Example", 1, lyricsBundle)
        )
        val files = mapOf(
            "rules/lrc.example.org/SYNCED.json" to syncedBundle,
            "rules/lyrics.example.org/LYRICS.json" to lyricsBundle
        )
        val controller = DesktopRulesHubController(
            db = db,
            scope = scope,
            client = signedCatalogClient(1_800_000_000_000L, entries, files),
            // Empty library -> NothingFound on fresh install, triggering "Switch on anyway?" prompt
            runRule = { _, t -> com.lirix.app.feature.lyrics.RuleOutcome.NotFound("u", t.title) }
        )

        val palette = buildDesktopThemePalette(AppThemeType.DEFAULT)
        val typography = DesktopFonts.createPrompterTypography()
        val scene = ImageComposeScene(width = 900, height = 720, density = Density(1f)) {
            CompositionLocalProvider(
                LocalLirixColors provides palette.tokens,
                LocalLirixTypography provides typography
            ) {
                MaterialTheme(colorScheme = palette.material) {
                    Column(Modifier.fillMaxSize()) {
                        DesktopRulesHubContent(controller = controller, onDismiss = {})
                    }
                }
            }
        }
        try {
            var nanos = 0L
            fun settle() {
                repeat(8) {
                    val img = scene.render(nanos)
                    nanos += 16_666_667L
                    img.close()
                }
            }
            settle()
            withTimeout(5_000) { controller.catalog.first { it is DesktopHubCatalog.Ready } }
            delay(50)
            settle()

            fun allNodes(): List<SemanticsNode> {
                val sceneField = ImageComposeScene::class.java.getDeclaredField("scene").apply { isAccessible = true }
                val canvasScene = sceneField.get(scene)
                val ownerField = canvasScene.javaClass.getDeclaredField("mainOwner").apply { isAccessible = true }
                val owner = ownerField.get(canvasScene)
                val semantics = owner.javaClass.getMethod("getSemanticsOwner").invoke(owner) as SemanticsOwner
                fun walk(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::walk)
                return walk(semantics.rootSemanticsNode)
            }
            fun nodeByTag(tag: String): SemanticsNode? =
                allNodes().firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
            fun allTexts(): List<String> = allNodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }

            // Both entries are visible initially
            assertNotNull("SYNCED entry should render", nodeByTag("hub-entry-lrc.example.org/SYNCED"))
            assertNotNull("LYRICS entry should render", nodeByTag("hub-entry-lyrics.example.org/LYRICS"))

            // Click SYNCED filter chip -> LYRICS entry disappears
            val syncedChip = nodeByTag("hub-filter-SYNCED")!!
            syncedChip.config[SemanticsActions.OnClick].action!!.invoke()
            settle()
            assertNotNull("SYNCED entry remains after SYNCED filter", nodeByTag("hub-entry-lrc.example.org/SYNCED"))
            assertNull("LYRICS entry hidden after SYNCED filter", nodeByTag("hub-entry-lyrics.example.org/LYRICS"))

            // Click Install on SYNCED entry -> NothingFound -> draft saved + inline prompt shown
            val installBtn = nodeByTag("hub-action-lrc.example.org/SYNCED")!!
            installBtn.config[SemanticsActions.OnClick].action!!.invoke()
            withTimeout(5_000) { controller.askAnyway.first { it != null } }
            delay(50)
            settle()

            assertNotNull("Nothing-found confirmation prompt must appear", nodeByTag("hub-nothing-found-prompt"))
            val draftRule = db.lyricsDao().getRuleById(SharedRulesHubInstaller.ruleId("lrc.example.org/SYNCED"))
            assertNotNull(draftRule)
            assertFalse("Rule must stay off as DRAFT before user confirms", draftRule!!.isEnabled)

            // Click "Switch on" -> rule activates and feedback banner appears
            val enableBtn = nodeByTag("hub-enable-anyway")!!
            enableBtn.config[SemanticsActions.OnClick].action!!.invoke()
            withTimeout(5_000) { controller.feedback.first { it != null } }
            delay(50)
            settle()

            val activeRule = db.lyricsDao().getRuleById(SharedRulesHubInstaller.ruleId("lrc.example.org/SYNCED"))
            assertTrue("Explicit activation must enable the hub draft", activeRule!!.isEnabled)
            assertFalse(SharedRulesHubInstaller.isDraft(activeRule))
            assertNotNull("Feedback banner must render", nodeByTag("hub-feedback"))
            assertTrue("UI should reflect installed state", allTexts().any { it.contains("Установлено") || it.contains("включено") })

            // Verify English localization parity
            LirixStrings.currentLanguage = InterfaceLanguage.EN
            settle()
            assertEquals("Rules hub", LirixStrings.message("Хаб правил"))
            assertEquals("Changed by you: not updated", LirixStrings.message("Изменено вами — не обновляется"))
            assertEquals("The catalogue is older than the one previously accepted and was refused.", LirixStrings.message("Каталог старее ранее принятого и отклонён для защиты от отката."))
        } finally {
            scene.close()
        }
    }
}
