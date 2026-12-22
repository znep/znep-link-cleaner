package com.example

import com.example.cleaner.NetworkRequestOutcome
import com.example.cleaner.NetworkTraceEntry
import com.example.cleaner.NetworkTraceEvent
import com.example.model.ArchiveCandidate
import com.example.model.ArchiveProvider
import com.example.model.ArchiveValidationStatus
import com.example.model.CleanResult
import com.example.model.GiftLinkCandidate
import com.example.model.GiftSourcePlatform
import com.example.model.GiftValidationStatus
import com.example.model.RedirectHop
import com.example.model.StrippedParam
import com.example.model.SyndicatedReprintCandidate
import com.example.model.SyndicatedSourcePlatform
import com.example.ui.glitchr.Glitchr3DMath
import com.example.ui.glitchr.GlitchrShape3D
import com.example.ui.glitchr.GlitchrSimulationEngine
import com.example.ui.glitchr.GlitchrSimulationState
import com.example.ui.glitchr.GlitchrSuccessEvaluator
import com.example.ui.glitchr.GlitchrSuccessKind
import com.example.ui.glitchr.GlitchrTelemetryMapper
import com.example.ui.glitchr.GlitchrTone
import com.example.ui.glitchr.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Glitchr3DOverlayTest {

    @Test
    fun `3D perspective projection clamps near camera plane without NaN or Infinity`() {
        val extreme = Vec3(1.5f, -2.0f, -100f)
        val projected = Glitchr3DMath.project3D(
            v = extreme,
            centerX = 540f,
            centerY = 960f,
            fov = 600f,
            cameraZ = 4.0f
        )
        assertTrue(projected.x.isFinite())
        assertTrue(projected.y.isFinite())
        assertTrue(projected.scale.isFinite())
        assertTrue(projected.scale > 0f)

        // Verify all canonical meshes + grand torus project cleanly
        GlitchrShape3D.entries.forEach { shape ->
            val mesh = Glitchr3DMath.meshForShape(shape)
            assertTrue(mesh.vertices.isNotEmpty())
            assertTrue(mesh.edges.isNotEmpty())
            val pts = Glitchr3DMath.projectMesh(mesh, 200f, 300f, 0.8f, 0.5f, 1.1f, 0.2f, 400f, 4.0f)
            assertEquals(mesh.vertices.size, pts.size)
            assertTrue(pts.all { it.x.isFinite() && it.y.isFinite() })
        }

        val torusPts = Glitchr3DMath.projectMesh(
            Glitchr3DMath.GRAND_TORUS, 200f, 300f, 1.0f, 0.7f, 1.2f, 0.3f, 400f, 4.5f
        )
        assertEquals(Glitchr3DMath.GRAND_TORUS.vertices.size, torusPts.size)
        assertTrue(torusPts.all { it.x.isFinite() && it.y.isFinite() })
    }

    @Test
    fun `telemetry mapper encodes category geometry, HTTP tone, bytes scale, latency speed, and technical callouts`() {
        val redirectEvent = NetworkTraceEvent(
            entry = NetworkTraceEntry(
                id = 1L,
                timestampMs = 1000L,
                category = "EXPAND",
                method = "HEAD",
                url = "https://t.co/abc123",
                statusCode = 301,
                durationMs = 82L,
                responseBytes = 320,
                locationHeader = "https://www.nytimes.com/2026/12/22/tech.html"
            ),
            outcome = NetworkRequestOutcome.SUCCESS
        )
        val redirectPkt = GlitchrTelemetryMapper.mapEventToPacket(redirectEvent, spawnIndex = 0)
        assertEquals(GlitchrShape3D.OCTAHEDRON, redirectPkt.shape)
        assertEquals(GlitchrTone.REDIRECT_SKY, redirectPkt.tone)
        assertTrue(redirectPkt.isRedirect)
        assertFalse(redirectPkt.hasInnerCore)
        assertFalse(redirectPkt.isSlowLatency)
        assertEquals("HEAD 301 · t.co", redirectPkt.primaryReadout)
        assertEquals("82ms → nytimes.com", redirectPkt.secondaryReadout)

        val archiveEvent = NetworkTraceEvent(
            entry = NetworkTraceEntry(
                id = 2L,
                timestampMs = 2000L,
                category = "ARCHIVE:WAYBACK",
                method = "GET",
                url = "https://web.archive.org/web/20261222/https://nytimes.com/story",
                statusCode = 200,
                durationMs = 1420L,
                responseBytes = 48_120,
                contentType = "text/html"
            ),
            outcome = NetworkRequestOutcome.SUCCESS
        )
        val archivePkt = GlitchrTelemetryMapper.mapEventToPacket(archiveEvent, spawnIndex = 1)
        assertEquals(GlitchrShape3D.CUBE, archivePkt.shape)
        assertEquals(GlitchrTone.SUCCESS_CYAN, archivePkt.tone)
        assertTrue(archivePkt.hasInnerCore)
        assertTrue(archivePkt.isSlowLatency)
        assertTrue(archivePkt.scale > redirectPkt.scale)
        assertTrue(archivePkt.spinSpeedX < redirectPkt.spinSpeedX)
        assertEquals("GET 200 · web.archive.org", archivePkt.primaryReadout)
        assertTrue(archivePkt.secondaryReadout.contains("1420ms"))
        assertTrue(archivePkt.secondaryReadout.contains("WAYBACK"))

        val giftBlockedEvent = NetworkTraceEvent(
            entry = NetworkTraceEntry(
                id = 3L,
                timestampMs = 3000L,
                category = "GIFT:REDDIT",
                method = "GET",
                url = "https://old.reddit.com/search",
                statusCode = 403,
                durationMs = 240L,
                responseBytes = 1024
            ),
            outcome = NetworkRequestOutcome.BLOCKED
        )
        val giftPkt = GlitchrTelemetryMapper.mapEventToPacket(giftBlockedEvent, spawnIndex = 2)
        assertEquals(GlitchrShape3D.DIAMOND_PRISM, giftPkt.shape)
        assertEquals(GlitchrTone.BLOCKED_MAGENTA, giftPkt.tone)

        val reprintRateLimited = NetworkTraceEvent(
            entry = NetworkTraceEntry(
                id = 4L,
                timestampMs = 4000L,
                category = "SYNDICATE:DDG",
                method = "GET",
                url = "https://html.duckduckgo.com/html/?q=test",
                statusCode = 202,
                durationMs = 300L,
                note = "bot challenge"
            ),
            outcome = NetworkRequestOutcome.RATE_LIMITED
        )
        val reprintPkt = GlitchrTelemetryMapper.mapEventToPacket(reprintRateLimited, spawnIndex = 3)
        assertEquals(GlitchrShape3D.TETRAHEDRON, reprintPkt.shape)
        assertEquals(GlitchrTone.THROTTLED_AMBER, reprintPkt.tone)
        assertEquals("DDG", reprintPkt.categoryBadge)

        val accessProbe = NetworkTraceEvent(
            entry = NetworkTraceEntry(
                id = 5L,
                timestampMs = 5000L,
                category = "ACCESS",
                method = "GET",
                url = "https://www.wsj.com/articles/test",
                statusCode = 404,
                durationMs = 190L
            ),
            outcome = NetworkRequestOutcome.NOT_FOUND
        )
        val accessPkt = GlitchrTelemetryMapper.mapEventToPacket(accessProbe, spawnIndex = 4)
        assertEquals(GlitchrShape3D.HEX_SCANNER, accessPkt.shape)
        assertEquals(GlitchrTone.NOT_FOUND_VIOLET, accessPkt.tone)

        val dripTokens = GlitchrTelemetryMapper.extractDripTokens(
            archiveEvent,
            strippedTrackerKeys = listOf("utm_source", "fbclid")
        )
        assertTrue(dripTokens.contains("web.archive.org"))
        assertTrue(dripTokens.contains("HTTP 200"))
        assertTrue(dripTokens.contains("utm_source"))
    }

    @Test
    fun `success evaluator enforces truthful gating and rejects unchanged or failed outcomes`() {
        val unchanged = CleanResult(
            originalText = "https://example.com/clean",
            cleanedText = "https://example.com/clean",
            originalUrl = "https://example.com/clean",
            cleanedUrl = "https://example.com/clean",
            domain = "example.com",
            strippedParams = emptyList(),
            bytesSaved = 0,
            percentReduction = 0,
            isEntireTextReplaced = true
        )
        assertNull(GlitchrSuccessEvaluator.evaluateExpandedCleanResult(unchanged, 1L))

        val expandedAndCleaned = CleanResult(
            originalText = "https://t.co/xyz",
            cleanedText = "https://example.com/article",
            originalUrl = "https://t.co/xyz",
            cleanedUrl = "https://example.com/article",
            domain = "example.com",
            strippedParams = listOf(StrippedParam("utm_source", "x", "Marketing", "desc")),
            bytesSaved = 42,
            percentReduction = 30,
            isEntireTextReplaced = true,
            expandedFromUrl = "https://t.co/xyz",
            redirectHops = listOf(RedirectHop(1, "https://example.com/article", "example.com", "HTTP 301"))
        )
        val cleanSignal = GlitchrSuccessEvaluator.evaluateExpandedCleanResult(expandedAndCleaned, 2L)
        assertNotNull(cleanSignal)
        assertEquals(GlitchrSuccessKind.LINK_EXPANDED_CLEANED, cleanSignal!!.kind)
        assertTrue(cleanSignal.metricLine.contains("1 HOP"))
        assertTrue(cleanSignal.metricLine.contains("1 TRACKER"))

        // Paywalled archive snapshot must NOT trigger victory
        val paywalledArchive = listOf(
            ArchiveCandidate(
                provider = ArchiveProvider.WAYBACK_MACHINE,
                archiveUrl = "https://web.archive.org/web/1/https://example.com",
                validationStatus = ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED
            )
        )
        assertNull(GlitchrSuccessEvaluator.evaluateArchiveCompletion(paywalledArchive, 3L))

        val verifiedArchive = listOf(
            ArchiveCandidate(
                provider = ArchiveProvider.WAYBACK_MACHINE,
                archiveUrl = "https://web.archive.org/web/1/https://example.com",
                validationStatus = ArchiveValidationStatus.VERIFIED_FULL_ARTICLE,
                estimatedWordCount = 920
            )
        )
        val archiveSignal = GlitchrSuccessEvaluator.evaluateArchiveCompletion(verifiedArchive, 4L)
        assertNotNull(archiveSignal)
        assertEquals(GlitchrSuccessKind.ARCHIVE_VERIFIED, archiveSignal!!.kind)
        assertTrue(archiveSignal.metricLine.contains("920W"))

        // Expired gift link must NOT trigger victory
        val expiredGift = listOf(
            GiftLinkCandidate(
                giftUrl = "https://nytimes.com/g?unlocked_article_code=abc",
                rawMatchedUrl = "https://nytimes.com/g",
                sourcePlatform = GiftSourcePlatform.BLUESKY,
                authorLabel = "@user",
                sourcePostUrl = "https://bsky.app/post/1",
                publisherName = "NYT",
                giftParamMatched = "unlocked_article_code",
                validationStatus = GiftValidationStatus.EXPIRED_OR_LOCKED
            )
        )
        assertNull(GlitchrSuccessEvaluator.evaluateGiftCompletion("NYT", expiredGift, 5L))

        val reprintSignal = GlitchrSuccessEvaluator.evaluateReprintCompletion(
            candidates = listOf(
                SyndicatedReprintCandidate(
                    reprintUrl = "https://chronline.com/story",
                    rawDiscoveredUrl = "https://chronline.com/story",
                    outletName = "The Chronicle",
                    domain = "chronline.com",
                    sourcePlatform = SyndicatedSourcePlatform.BING_NEWS,
                    headlineSimilarityPercent = 94
                )
            ),
            signalId = 6L
        )
        assertNotNull(reprintSignal)
        assertEquals(GlitchrSuccessKind.REPRINT_DISCOVERED, reprintSignal!!.kind)
        assertTrue(reprintSignal.metricLine.contains("94% MATCH"))
    }

    @Test
    fun `simulation engine wakes on network events and cleanly decays to exact dormant steady state`() {
        var state = GlitchrSimulationState.DORMANT
        assertTrue(state.isDormant)

        val event = NetworkTraceEvent(
            entry = NetworkTraceEntry(
                id = 10L,
                timestampMs = 1000L,
                category = "EXPAND",
                method = "GET",
                url = "https://bit.ly/demo",
                statusCode = 301,
                durationMs = 95L,
                responseBytes = 512,
                locationHeader = "https://example.org/post"
            ),
            outcome = NetworkRequestOutcome.SUCCESS
        )
        state = GlitchrSimulationEngine.onNetworkEvent(state, event, listOf("utm_medium"))
        assertFalse(state.isDormant)
        assertEquals(1, state.packets.size)
        assertFalse(state.impulse.isZero)

        val winSignal = GlitchrSuccessEvaluator.evaluateArchiveCompletion(
            candidates = listOf(
                ArchiveCandidate(
                    provider = ArchiveProvider.PERMA_CC,
                    archiveUrl = "https://perma.cc/ABCD-1234",
                    validationStatus = ArchiveValidationStatus.VERIFIED_FULL_ARTICLE
                )
            ),
            signalId = 11L
        )!!
        state = GlitchrSimulationEngine.onGrandSuccess(state, winSignal)
        assertNotNull(state.finale)

        // Simulate 4.5 seconds of idle frames after network activity ends
        repeat(150) {
            state = GlitchrSimulationEngine.step(state, dtSec = 0.03f, isNetworkActive = false)
        }

        // Must return cleanly to exact zero steady state
        assertTrue("Expected dormant steady state after decay", state.isDormant)
        assertEquals(0f, state.gridAlpha, 0.0001f)
        assertTrue(state.packets.isEmpty())
        assertTrue(state.dripColumns.isEmpty())
        assertNull(state.finale)
        assertTrue(state.impulse.isZero)
    }
}
