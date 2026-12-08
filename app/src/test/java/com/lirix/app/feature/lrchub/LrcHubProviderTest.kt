package com.lirix.app.feature.lrchub

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.feature.AggregatedLyricsProvider
import com.lirix.app.feature.LyricsProvider
import com.lirix.app.feature.LyricsResult
import com.lirix.app.feature.LyricsSourceIds
import com.lirix.app.feature.lyrics.ContentRejector
import com.lirix.app.feature.lyrics.LookupTarget
import com.lirix.app.feature.lyrics.RejectionOutcome
import com.lirix.app.lrchub.LrcHubClient
import com.lirix.app.lrchub.LrcHubCrypto
import com.lirix.app.lrchub.LrcHubError
import com.lirix.app.lrchub.LrcHubFingerprint
import com.lirix.app.lrchub.LrcHubHttpRequest
import com.lirix.app.lrchub.LrcHubHttpResponse
import com.lirix.app.lrchub.LrcHubReportReason
import com.lirix.app.lrchub.LrcHubResult
import com.lirix.app.lrchub.LrcHubTransport
import com.lirix.app.lrchub.LrcHubUrlPolicy
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.ContentRejection
import com.lirix.app.storage.LyricsAttribution
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.runBlocking

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * LRC Hub on Android (SPEC-LRC-HUB-01): opt-in with zero network, fingerprint-only lookups, the
 * place in the cascade, the manual-lyrics guarantee and report → rejection. Real settings
 * (SharedPreferences), real client, validator and Room; only the HTTP transport is a fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LrcHubProviderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var settings: LrcHubSettings
    private val hub = FakeHub()
    private val track = TrackEntity(trackKey = "hub-track", title = "Звезда по имени Солнце (Remastered)", artist = "Кино", sourcePackage = "test")
    private val fp = LrcHubFingerprint.computeTrackFingerprint("Кино", "Звезда по имени Солнце")
    private val first = "a".repeat(32)
    private val second = "b".repeat(32)

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val suffix = System.nanoTime()
        settings = LrcHubSettings(context.getSharedPreferences("hub-test-$suffix", Context.MODE_PRIVATE),
            context.getSharedPreferences("hub-test-id-$suffix", Context.MODE_PRIVATE))
        hub.entries = listOf(entry(first, lrc("first")), entry(second, lrc("second")))
    }

    @After fun cleanup() = db.close()

    private fun lrc(tag: String, lines: Int = 6) =
        (0 until lines).joinToString("\n") { i -> String.format(java.util.Locale.ROOT, "[00:%02d.00]%s line %d", 5 + i * 4, tag, i) }

    private fun entry(id: String, text: String, author: String = "0123abcd") =
        """{"id":"$id","trackFp":"$fp","durationMs":0,"lrcText":${org.json.JSONObject.quote(text)},"lineCount":6,"author":"$author","createdAt":1,"likes":3,"reports":0,"score":0.4}"""

    private fun provider() = LrcHubLyricsProvider(settings, { origin -> LrcHubClient(origin, hub) }, durationMsProvider = { 215_000L })

    private fun activate() {
        settings.setEnabled(true)
        assertNull(settings.setBaseUrl("https://lrc.example.org/"))
    }

    private val lrcLib = object : LyricsProvider {
        var calls = 0
        override suspend fun getLyrics(track: TrackEntity, rejectedSourceIds: Set<String>, forceNetwork: Boolean): LyricsResult {
            calls++
            return LyricsResult(true, "[00:01.00]lrclib", "LRCLIB", syncedLyrics = "[00:01.00]lrclib", plainLyrics = "lrclib", sourceId = LyricsSourceIds.LRCLIB)
        }
    }

    private fun aggregated() = AggregatedLyricsProvider(lrcLibProvider = lrcLib, fallbackScraper = null, lyricsDao = null,
        additionalLookup = { _, _ -> null }, lrcHubProvider = provider())

    @Test fun offByDefaultAndNothingIsSentUntilOptIn() = runBlocking {
        assertFalse(settings.enabled.value)
        assertEquals(LrcHubSettings.DEFAULT_BASE_URL, settings.baseUrl.value)
        assertFalse(settings.isCustomBaseUrl())
        assertFalse(settings.isActive())
        assertNull(settings.activeOrigin())
        assertEquals(LyricsSourceIds.NONE, provider().getLyrics(track, emptySet(), true).sourceId)
        assertEquals(LrcHubUrlPolicy.Violation.NOT_HTTPS, settings.setBaseUrl("http://lrc.example.org"))
        assertEquals(LrcHubUrlPolicy.Violation.IP_OR_LOCAL, settings.setBaseUrl("https://192.168.0.2"))
        assertEquals(LrcHubSettings.DEFAULT_BASE_URL, settings.baseUrl.value)
        assertEquals(LyricsSourceIds.NONE, provider().getLyrics(track, emptySet(), true).sourceId)
        assertNull(settings.setBaseUrl("https://lrc.example.org")) // custom address, still switched off
        assertTrue(settings.isCustomBaseUrl())
        assertEquals(LyricsSourceIds.NONE, provider().getLyrics(track, emptySet(), true).sourceId)
        val actions = LrcHubActions(settings, hub)
        assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), actions.check("https://lrc.example.org"))
        assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), actions.publish("Кино", "Звезда", 0, lrc("x")))
        assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), actions.setLiked(first, true))
        // The cascade falls through to LRCLIB untouched while disabled.
        assertEquals(LyricsSourceIds.LRCLIB, aggregated().getLyrics(track, emptySet(), true).sourceId)
        assertTrue("no request may leave the device before opt-in", hub.requests.isEmpty())
        assertNull("no key is created before the first write", settings.keyId.value)
        // Reset restores the default server; enabling activates it immediately without manual URL setup.
        settings.resetBaseUrl()
        assertFalse(settings.isCustomBaseUrl())
        assertEquals(LrcHubSettings.DEFAULT_BASE_URL, settings.baseUrl.value)
        settings.setEnabled(true)
        assertTrue(settings.isActive())
        assertEquals(LrcHubSettings.DEFAULT_BASE_URL, settings.activeOrigin())
    }

    @Test fun lookupSendsOnlyTheFingerprintAndReturnsAttributedCommunityLrc() = runBlocking {
        activate()
        val result = provider().getLyrics(track, emptySet(), true)
        val request = hub.requests.single()
        assertEquals("https://lrc.example.org/v1/lrc?fp=$fp&durationMs=215000&limit=5", request.url)
        val sent = (request.url + request.headers + (request.body?.let { String(it) } ?: "")).lowercase()
        listOf("кино", "звезда", "remaster", "%d0").forEach { assertFalse(it, sent.contains(it)) }
        assertTrue(request.headers.keys.none { it.startsWith("X-Lirix") })
        assertEquals(lrcHubSourceId(first), result.sourceId)
        assertEquals("community:lrc-hub:$first", result.sourceId)
        assertEquals(lrc("first"), result.syncedLyrics)
        assertEquals((0 until 6).joinToString("\n") { "first line $it" }, result.plainLyrics)
        val attribution = LyricsAttribution.decode(result.sourceAttributionJson).lyrics!!
        assertEquals(result.sourceId, attribution.sourceId)
        assertEquals("https://lrc.example.org", attribution.sourceUrl)
        assertEquals("key:0123abcd", attribution.author)
        assertEquals(first, parseLrcHubEntryId(result.sourceId))
        assertNull(parseLrcHubEntryId("community:lrc-hub:../x"))
        assertNull(parseLrcHubEntryId(LyricsSourceIds.LRCLIB))
    }

    @Test fun rejectedReportedAndInvalidEntriesAreSkipped() = runBlocking {
        activate()
        assertEquals(lrcHubSourceId(second), provider().getLyrics(track, setOf(lrcHubSourceId(first)), true).sourceId)
        settings.markReported(second)
        assertEquals(LyricsSourceIds.NONE, provider().getLyrics(track, setOf(lrcHubSourceId(first)), true).sourceId)
        // The server is not trusted: markup and foreign fingerprints never reach the screen.
        hub.entries = listOf(entry("c".repeat(32), lrc("bad") + "\n[00:40.00]<b>x</b>"),
            entry("d".repeat(32), lrc("short", 3)), entry(first, lrc("fine")))
        assertEquals(lrcHubSourceId(first), provider().getLyrics(track, emptySet(), true).sourceId)
        hub.response = { LrcHubHttpResponse.Unreachable }
        assertEquals(LyricsSourceIds.NONE, provider().getLyrics(track, emptySet(), true).sourceId)
    }

    @Test fun communityLrcComesAfterRulesAndBeforeLrclibInBothPaths() = runBlocking {
        activate()
        val shown = aggregated().getLyrics(track, emptySet(), true)
        assertEquals(lrcHubSourceId(first), shown.sourceId)
        assertEquals(0, lrcLib.calls)
        val candidate = aggregated().acquireAutomatic(track, LookupTarget.LYRICS, emptySet())
        assertEquals(lrcHubSourceId(first), candidate.synced!!.sourceId)
        assertEquals("https://lrc.example.org", candidate.synced!!.sourceUrl)
        assertEquals((0 until 6).joinToString("\n") { "first line $it" }, candidate.plain!!.text)
        assertEquals(0, lrcLib.calls)
        // Every hub entry rejected for this track: LRCLIB answers as before.
        val rejected = setOf(lrcHubSourceId(first), lrcHubSourceId(second))
        assertEquals(LyricsSourceIds.LRCLIB, aggregated().acquireAutomatic(track, LookupTarget.LYRICS, rejected).synced!!.sourceId)
        assertEquals(1, lrcLib.calls)
    }

    @Test fun manualAndStudioLyricsAreNeverReplacedByCommunityLrc() = runBlocking {
        activate()
        db.musicDao().insertOrUpdateTrack(track)
        val manual = LyricsCacheEntity(track.trackKey, "my own words", "[00:01.00]my own words", null, null, "USER:STUDIO")
        db.lyricsDao().saveLyrics(manual)
        val candidate = aggregated().acquireAutomatic(track, LookupTarget.LYRICS, db.lyricsDao().getRejectedSourceIds(track.trackKey).toSet())
        assertEquals(lrcHubSourceId(first), candidate.synced!!.sourceId)
        db.lyricsDao().fillMissingAutomaticLookup(track.trackKey, candidate)
        assertEquals(manual.copy(updatedAt = db.lyricsDao().getLyrics(track.trackKey)!!.updatedAt), db.lyricsDao().getLyrics(track.trackKey))
        assertNull("manual words are not a hub entry", lrcHubEntryIdOf(db.lyricsDao().getLyrics(track.trackKey)))
        // A report while manual words are shown only records the rejection.
        assertNull(rejector().reject(track.trackKey, first))
        assertEquals("USER:STUDIO", db.lyricsDao().getLyrics(track.trackKey)!!.provider)
        assertTrue(lrcHubSourceId(first) in db.lyricsDao().getRejectedSourceIds(track.trackKey))
    }

    @Test fun reportingTheShownEntryReplacesItWithTheNextSource() = runBlocking {
        activate()
        db.musicDao().insertOrUpdateTrack(track)
        db.lyricsDao().fillMissingAutomaticLookup(track.trackKey, aggregated().acquireAutomatic(track, LookupTarget.LYRICS, emptySet()))
        val stored = db.lyricsDao().getLyrics(track.trackKey)!!
        assertEquals(lrcHubSourceId(first), ContentRejection.lyricsSource(stored))
        assertEquals(first, lrcHubEntryIdOf(stored))
        // The report is sent for the entry captured at the tap and marks it on this device.
        val result = LrcHubActions(settings, hub).report(first, LrcHubReportReason.BAD_TIMING)
        assertTrue(result is LrcHubResult.Ok)
        assertEquals("https://lrc.example.org/v1/lrc/$first/report", hub.requests.last().url)
        assertEquals("""{"reason":"BAD_TIMING"}""", String(hub.requests.last().body!!))
        assertTrue(first in settings.reportedIds.value)
        val outcome = rejector().reject(track.trackKey, first)
        assertTrue(outcome is RejectionOutcome.Replaced)
        assertEquals(lrcHubSourceId(second), (outcome as RejectionOutcome.Replaced).newSourceId)
        assertEquals(lrc("second"), db.lyricsDao().getLyrics(track.trackKey)!!.syncedLyricsLrc)
        // Reporting an entry that is not shown records it without touching the words.
        assertNull(rejector().reject(track.trackKey, "e".repeat(32)))
        assertEquals(lrc("second"), db.lyricsDao().getLyrics(track.trackKey)!!.syncedLyricsLrc)
        assertTrue(lrcHubSourceId("e".repeat(32)) in db.lyricsDao().getRejectedSourceIds(track.trackKey))
    }

    @Test fun writesAreSignedWithALazyDeviceKeyThatSurvivesRestartAndRotates() = runBlocking {
        activate()
        val prefs = "hub-key-${System.nanoTime()}"
        val a = LrcHubSettings(context.getSharedPreferences("$prefs-main", Context.MODE_PRIVATE), context.getSharedPreferences(prefs, Context.MODE_PRIVATE))
        a.setEnabled(true); a.setBaseUrl("https://lrc.example.org")
        assertNull(a.keyId.value)
        hub.response = { _ -> LrcHubHttpResponse.Received(200, """{"id":"$first","liked":true,"likes":4,"reports":0,"score":0.5}""".toByteArray()) }
        val vote = LrcHubActions(a, hub).setLiked(first, true)
        assertTrue(vote is LrcHubResult.Ok)
        assertTrue(first in a.likedIds.value)
        val keyId = a.keyId.value!!
        val request = hub.requests.last()
        assertEquals(keyId, request.headers.getValue("X-Lirix-Key-Id"))
        val payload = listOf("POST", "/v1/lrc/$first/vote", request.headers.getValue("X-Lirix-Timestamp"),
            request.headers.getValue("X-Lirix-Nonce"), LrcHubCrypto.sha256Hex(request.body!!)).joinToString("\n")
        val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(request.headers.getValue("X-Lirix-PubKey"))))
        val p1363 = Base64.getUrlDecoder().decode(request.headers.getValue("X-Lirix-Signature"))
        assertEquals(64, p1363.size)
        // The JDK's own P1363 verifier, independent of the app's DER conversion.
        val verified = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(publicKey); update(payload.toByteArray()); verify(p1363)
        }
        assertTrue(verified)
        // A restart reads the same key; a reset makes a new one and forgets this key's marks.
        val b = LrcHubSettings(context.getSharedPreferences("$prefs-main", Context.MODE_PRIVATE), context.getSharedPreferences(prefs, Context.MODE_PRIVATE))
        assertEquals(keyId, b.keyId.value)
        assertEquals(keyId, b.getOrCreateIdentity().keyId)
        assertEquals(setOf(first), b.likedIds.value)
        val rotated = b.rotateIdentity()
        assertNotEquals(keyId, rotated.keyId)
        assertEquals(rotated.keyId, b.keyId.value)
        assertTrue(b.likedIds.value.isEmpty() && b.reportedIds.value.isEmpty())
    }

    @Test fun localMarksAreBoundedAndIgnoreForeignIds() {
        repeat(LrcHubSettings.MAX_MARKS + 20) { settings.markReported(String.format(java.util.Locale.ROOT, "%032x", it)) }
        assertEquals(LrcHubSettings.MAX_MARKS, settings.reportedIds.value.size)
        assertFalse(String.format(java.util.Locale.ROOT, "%032x", 0) in settings.reportedIds.value)
        settings.markLiked("../../etc", true)
        assertTrue(settings.likedIds.value.isEmpty())
    }

    private fun rejector(): CommunityLrcRejector {
        val lookup: suspend (String, LookupTarget) -> Unit = { key, target ->
            val rejected = db.lyricsDao().getRejectedSourceIds(key).toSet()
            db.lyricsDao().fillMissingAutomaticLookup(key, aggregated().acquireAutomatic(track, target, rejected))
        }
        return CommunityLrcRejector(db.lyricsDao(), ContentRejector(db.lyricsDao(), clock = { 2_000L }, lookup = lookup), clock = { 2_000L })
    }

    private inner class FakeHub : LrcHubTransport {
        val requests = mutableListOf<LrcHubHttpRequest>()
        var entries: List<String> = emptyList()
        var response: (LrcHubHttpRequest) -> LrcHubHttpResponse = { request ->
            val body = when {
                request.url.contains("/v1/lrc?") -> """{"entries":[${entries.joinToString(",")}]}"""
                request.url.endsWith("/report") -> """{"id":"${request.url.split('/').dropLast(1).last()}","alreadyReported":false,"status":"active","likes":0,"reports":1}"""
                request.url.endsWith("/v1/health") -> """{"ok":true,"service":"lirix-lrc-hub","version":1}"""
                else -> """{"error":"not_found"}"""
            }
            LrcHubHttpResponse.Received(200, body.toByteArray())
        }
        override suspend fun execute(request: LrcHubHttpRequest): LrcHubHttpResponse {
            requests += request
            return response(request)
        }
    }
}
