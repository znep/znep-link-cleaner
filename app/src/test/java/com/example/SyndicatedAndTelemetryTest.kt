package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.cleaner.AccessRestrictionDetector
import com.example.cleaner.ArchiveShareFormatter
import com.example.cleaner.NetworkRequestOutcome
import com.example.cleaner.NetworkTraceEntry
import com.example.cleaner.NetworkTraceRecorder
import com.example.cleaner.SyndicatedReprintDiscoveryEngine
import com.example.data.AppDatabase
import com.example.data.NetworkCategoryStatEntity
import com.example.data.NetworkTelemetryRepository
import com.example.model.AccessAssessment
import com.example.model.AccessRestrictionType
import com.example.model.SyndicatedSourcePlatform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyndicatedAndTelemetryTest {

    // ─────────────────────────────────────────────────────────────────────────────
    // Syndicated Reprint Discovery & Strict Verification Tests
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun `seattle times to chronline WA vs Washington state headline normalization matches cleanly`() {
        val seattleUrl = "https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/"
        val chronlineHeadline = "Secret planning ahead of massive Amazon data centers in Washington state sparks fury"

        val assessment = AccessRestrictionDetector.assessOffline(seattleUrl, offlineOnlyMode = false)
        val fingerprint = SyndicatedReprintDiscoveryEngine.extractArticleFingerprint(seattleUrl, assessment)
        assertNotNull("Expected fingerprint from Seattle Times slug", fingerprint)
        fingerprint!!

        val sim = SyndicatedReprintDiscoveryEngine.computeHeadlineSimilarity(
            fingerprint.normalizedTokens,
            chronlineHeadline
        )
        assertTrue(
            "Expected >= 95% similarity after WA <-> Washington state normalization, got ${sim.overlapRatio}",
            sim.overlapRatio >= 0.95
        )

        val queries = SyndicatedReprintDiscoveryEngine.buildSearchQueries(fingerprint)
        assertTrue("Expected search queries", queries.isNotEmpty())
        assertTrue(
            "Expected primary query to exclude original domain",
            queries.first().contains("-site:seattletimes.com")
        )
        assertFalse(
            "Expected primary query to drop short state code 'wa' so full state name matches too",
            queries.first().lowercase().contains(" wa ")
        )
    }

    @Test
    fun `bing news rss unwraps apiclick url and extracts chronline candidate`() {
        val seattleUrl = "https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/"
        val fp = SyndicatedReprintDiscoveryEngine.extractArticleFingerprint(seattleUrl, null)!!

        val bingRssXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0" xmlns:News="http://www.bing.com/news">
              <channel>
                <item>
                  <title>Secret planning ahead of massive Amazon data centers in Washington state sparks fury</title>
                  <link>https://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;aid=&amp;tid=abc&amp;url=https%3a%2f%2fwww.chronline.com%2fstories%2fsecret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury%2c413768&amp;c=123</link>
                  <pubDate>Sun, 20 Dec 2026 08:00:00 GMT</pubDate>
                  <News:Source>The Chronicle</News:Source>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val items = SyndicatedReprintDiscoveryEngine.parseBingNewsRss(bingRssXml, fp)
        assertEquals(1, items.size)
        assertEquals(
            "https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768",
            items.first().url
        )
        assertEquals("The Chronicle", items.first().outletName)
        assertTrue("Expected high preliminary similarity", items.first().preliminarySimilarity >= 0.90)
    }

    @Test
    fun `google news rss extracts source domain and decodes legacy base64 article url`() {
        val seattleUrl = "https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/"
        val fp = SyndicatedReprintDiscoveryEngine.extractArticleFingerprint(seattleUrl, null)!!

        val targetUrl = "https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768"
        val payloadBytes = byteArrayOf(0x08, 0x13, 0x22, targetUrl.length.toByte()) + targetUrl.toByteArray(Charsets.UTF_8)
        val encodedArticleId = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes)
        val googleNewsLink = "https://news.google.com/rss/articles/$encodedArticleId?oc=5"

        val decoded = SyndicatedReprintDiscoveryEngine.decodeGoogleNewsLegacyUrl(googleNewsLink)
        assertEquals(targetUrl, decoded)

        val googleRssXml = """
            <rss version="2.0"><channel><item>
              <title>Secret planning ahead of massive Amazon data centers in Washington state sparks fury - The Chronicle</title>
              <link>$googleNewsLink</link>
              <pubDate>Sun, 20 Dec 2026 08:00:00 GMT</pubDate>
              <source url="https://www.chronline.com">The Chronicle</source>
            </item></channel></rss>
        """.trimIndent()

        val parsed = SyndicatedReprintDiscoveryEngine.parseGoogleNewsRss(googleRssXml, fp)
        assertEquals(1, parsed.size)
        assertEquals("https://www.chronline.com", parsed.first().sourceDomainHint)
        assertEquals("The Chronicle", parsed.first().outletName)
        assertTrue(parsed.first().preliminarySimilarity >= 0.90)
    }

    @Test
    fun `duckduckgo html unwraps uddg redirect links cleanly`() {
        val seattleUrl = "https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/"
        val fp = SyndicatedReprintDiscoveryEngine.extractArticleFingerprint(seattleUrl, null)!!

        val ddgHtml = """
            <html><body>
              <div class="result">
                <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.chronline.com%2Fstories%2Fsecret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury%2C413768&amp;rut=abc123">
                  Secret planning ahead of massive Amazon data centers in Washington state sparks fury | The Chronicle
                </a>
              </div>
            </body></html>
        """.trimIndent()

        val items = SyndicatedReprintDiscoveryEngine.parseDuckDuckGoHtml(ddgHtml, fp)
        assertEquals(1, items.size)
        assertEquals(
            "https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768",
            items.first().url
        )
        assertTrue(items.first().preliminarySimilarity >= 0.90)
    }

    @Test
    fun `strict verification accepts genuine unlocked syndicated reprint and rejects paywalled mirror and unrelated coverage`() {
        val seattleUrl = "https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/"
        val assessment = AccessAssessment(
            targetUrl = seattleUrl,
            restrictionType = AccessRestrictionType.PAYWALL,
            detectedTitle = "Secret planning ahead of massive Amazon data centers in WA sparks fury",
            detectedPublisherName = "The Seattle Times",
            detectedAuthors = listOf("Hal Bernton"),
            detectedLeadText = "Local residents and public utility officials in rural Washington expressed frustration after learning about confidential negotiations."
        )
        val fp = SyndicatedReprintDiscoveryEngine.extractArticleFingerprint(seattleUrl, assessment)!!

        val longParagraphs = (1..8).joinToString("\n") { idx ->
            "<p>Paragraph $idx: Local residents and public utility officials in rural Washington expressed frustration after learning about confidential negotiations surrounding massive Amazon data center expansion across central and eastern counties, raising questions about regional power grid reliability, hydropower allocation, water consumption, and transparency in public utility district planning documents reviewed by reporters.</p>"
        }

        // Case 1: Genuine unlocked syndicated reprint on Chronline with Seattle Times credit & byline
        val unlockedReprintHtml = """
            <html>
              <head>
                <title>Secret planning ahead of massive Amazon data centers in Washington state sparks fury | The Chronicle</title>
                <meta property="og:site_name" content="The Chronicle" />
                <meta name="author" content="By Hal Bernton / The Seattle Times" />
              </head>
              <body>
                <article>
                  <h1>Secret planning ahead of massive Amazon data centers in Washington state sparks fury</h1>
                  <div class="byline">By Hal Bernton — The Seattle Times (Distributed via Tribune News Service)</div>
                  $longParagraphs
                </article>
              </body>
            </html>
        """.trimIndent()

        val verified = SyndicatedReprintDiscoveryEngine.evaluateSyndicatedCandidateHtml(
            candidateUrl = "https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768",
            rawDiscoveredUrl = "https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768",
            candidateOutletHint = "The Chronicle",
            sourcePlatform = SyndicatedSourcePlatform.BING_NEWS,
            publishedAtDisplay = "Sun, 20 Dec 2026",
            html = unlockedReprintHtml,
            fingerprint = fp
        )
        assertNotNull("Genuine unlocked reprint must pass strict verification", verified.verifiedCandidate)
        assertNull(verified.rejectedCandidate)
        assertTrue(verified.verifiedCandidate!!.matchProofs.isNotEmpty())
        assertEquals("The Chronicle", verified.verifiedCandidate!!.outletName)

        // Case 2: Paywalled mirror must be strictly rejected even with identical headline
        val paywalledMirrorHtml = """
            <html>
              <head>
                <title>Secret planning ahead of massive Amazon data centers in Washington state sparks fury</title>
                <script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":false}</script>
              </head>
              <body>
                <h1>Secret planning ahead of massive Amazon data centers in Washington state sparks fury</h1>
                <div class="paywall-barrier">Subscribe now to continue reading this article. Already a subscriber? Sign in.</div>
                <p>Local residents in Washington learned about secret data center planning.</p>
              </body>
            </html>
        """.trimIndent()

        val rejectedPaywalled = SyndicatedReprintDiscoveryEngine.evaluateSyndicatedCandidateHtml(
            candidateUrl = "https://www.otherpaywall.com/stories/amazon-data-centers",
            rawDiscoveredUrl = "https://www.otherpaywall.com/stories/amazon-data-centers",
            candidateOutletHint = "Other Paywall",
            sourcePlatform = SyndicatedSourcePlatform.DUCKDUCKGO,
            publishedAtDisplay = null,
            html = paywalledMirrorHtml,
            fingerprint = fp
        )
        assertNull("Paywalled mirror must NEVER pass strict verification", rejectedPaywalled.verifiedCandidate)
        assertNotNull("Paywalled mirror should be logged as a rejected candidate", rejectedPaywalled.rejectedCandidate)

        // Case 3: Unrelated commentary blog on similar topic must be rejected
        val unrelatedHtml = """
            <html>
              <head>
                <title>Why cloud computing stocks are rising in 2026</title>
                <meta property="og:site_name" content="Finance Commentary" />
              </head>
              <body>
                <article>
                  <h1>Why cloud computing stocks are rising in 2026</h1>
                  ${(1..8).joinToString("\n") { idx ->
            "<p>Investment analysis section $idx discusses quarterly cloud computing revenue growth, server chip manufacturing supply chains, capital expenditure forecasts, and institutional earnings targets across hyperscale technology companies operating facilities worldwide throughout the upcoming fiscal calendar year.</p>"
        }}
                </article>
              </body>
            </html>
        """.trimIndent()

        val rejectedUnrelated = SyndicatedReprintDiscoveryEngine.evaluateSyndicatedCandidateHtml(
            candidateUrl = "https://www.financeblog.example/cloud-stocks-2026",
            rawDiscoveredUrl = "https://www.financeblog.example/cloud-stocks-2026",
            candidateOutletHint = "Finance Commentary",
            sourcePlatform = SyndicatedSourcePlatform.BING_NEWS,
            publishedAtDisplay = null,
            html = unrelatedHtml,
            fingerprint = fp
        )
        assertNull("Unrelated commentary must be strictly rejected", rejectedUnrelated.verifiedCandidate)
        assertNotNull(rejectedUnrelated.rejectedCandidate)
    }

    @Test
    fun `syndicated clipboard bundle formats original and free reprint clearly`() {
        val bundle = ArchiveShareFormatter.formatSyndicatedClipboardBundle(
            originalUrl = "https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/",
            reprintUrl = "https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768",
            outletName = "The Chronicle",
            restrictionType = AccessRestrictionType.PAYWALL,
            title = "Secret planning ahead of massive Amazon data centers in WA sparks fury"
        )
        assertTrue(bundle.contains("Original (Paywalled): https://www.seattletimes.com/"))
        assertTrue(bundle.contains("Free Reprint (The Chronicle): https://www.chronline.com/"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Local HTTP Telemetry Classification, Redaction, Room Rollups & Export Tests
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun `network trace recorder classifies outcomes accurately and redacts sensitive query tokens`() {
        assertEquals(
            NetworkRequestOutcome.BLOCKED,
            NetworkTraceRecorder.classifyOutcome(statusCode = 403, note = "Reddit blocked unauthenticated JSON")
        )
        assertEquals(
            NetworkRequestOutcome.RATE_LIMITED,
            NetworkTraceRecorder.classifyOutcome(statusCode = 429, note = "Too Many Requests")
        )
        assertEquals(
            NetworkRequestOutcome.RATE_LIMITED,
            NetworkTraceRecorder.classifyOutcome(statusCode = 200, note = "CAPTCHA challenge detected")
        )
        assertEquals(
            NetworkRequestOutcome.NOT_FOUND,
            NetworkTraceRecorder.classifyOutcome(statusCode = 404, note = "No Wayback snapshot")
        )
        assertEquals(
            NetworkRequestOutcome.SUCCESS,
            NetworkTraceRecorder.classifyOutcome(statusCode = 200, note = "Verified unlocked")
        )
        assertEquals(
            NetworkRequestOutcome.ERROR,
            NetworkTraceRecorder.classifyOutcome(statusCode = null, note = "SocketTimeoutException")
        )

        val sensitiveUrl = "https://www.nytimes.com/article.html?unlocked_article_code=1.SECRET_TOKEN_XYZ&access_token=abc123&page=2"
        val sanitized = NetworkTraceRecorder.sanitizeUrlForTelemetry(sensitiveUrl)
        assertFalse("Gift token must be redacted in telemetry logs", sanitized.contains("SECRET_TOKEN_XYZ"))
        assertFalse("Access token must be redacted in telemetry logs", sanitized.contains("abc123"))
        assertTrue("Safe query params should remain readable", sanitized.contains("page=2"))
    }

    @Test
    fun `consistently failing lookup detector flags reddit 403 blocks but not archive 404 misses`() {
        val redditFailing = NetworkCategoryStatEntity(
            category = "GIFT:REDDIT",
            displayName = "Reddit Gift Search",
            groupName = "Gift Links",
            totalCount = 5,
            successCount = 0,
            notFoundCount = 0,
            blockedCount = 5,
            rateLimitedCount = 0,
            errorCount = 0,
            lastStatusCode = 403,
            lastOutcome = NetworkRequestOutcome.BLOCKED.name,
            lastNote = "HTTP 403 Blocked"
        )
        assertTrue("Reddit 0/5 blocked lookups must be flagged as consistently failing", redditFailing.isConsistentlyFailing)
        assertEquals(0, redditFailing.workingRatePercent)

        val ghostarchiveNotFound = NetworkCategoryStatEntity(
            category = "ARCHIVE:GHOSTARCHIVE",
            displayName = "Ghostarchive",
            groupName = "Web Archives",
            totalCount = 5,
            successCount = 1,
            notFoundCount = 4,
            blockedCount = 0,
            rateLimitedCount = 0,
            errorCount = 0,
            lastStatusCode = 404,
            lastOutcome = NetworkRequestOutcome.NOT_FOUND.name,
            lastNote = "HTTP 404 Not archived"
        )
        assertFalse("Normal HTTP 404 'not archived' responses must NOT be flagged as broken", ghostarchiveNotFound.isConsistentlyFailing)
        assertEquals(100, ghostarchiveNotFound.workingRatePercent)
    }

    @Test
    fun `room telemetry dao atomically aggregates rollups prunes rolling buffer and exports valid json`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val repo = NetworkTelemetryRepository(db.networkTelemetryDao())

            // Simulate 3 failing Reddit lookups (HTTP 403)
            repeat(3) { idx ->
                repo.recordEntry(
                    entry = NetworkTraceEntry(
                        id = idx.toLong() + 1,
                        timestampMs = 1_766_000_000_000L + idx * 1000L,
                        category = "GIFT:REDDIT",
                        method = "GET",
                        url = "https://www.reddit.com/search.json?q=test",
                        statusCode = 403,
                        durationMs = 180L,
                        responseBytes = 512,
                        note = "Reddit HTTP 403 blocked"
                    ),
                    outcome = NetworkRequestOutcome.BLOCKED,
                    appVersion = "31.0"
                )
            }

            // Simulate 2 successful Bing News RSS lookups
            repeat(2) { idx ->
                repo.recordEntry(
                    entry = NetworkTraceEntry(
                        id = idx.toLong() + 10,
                        timestampMs = 1_766_000_010_000L + idx * 1000L,
                        category = "SYNDICATE:BING_NEWS",
                        method = "GET",
                        url = "https://www.bing.com/news/search?q=amazon+data+centers&format=rss",
                        statusCode = 200,
                        durationMs = 240L,
                        responseBytes = 14_200,
                        note = "Found 1 verified reprint"
                    ),
                    outcome = NetworkRequestOutcome.SUCCESS,
                    appVersion = "31.0"
                )
            }

            val stats = repo.categoryStats.first()
            assertEquals(2, stats.size)

            val redditStat = stats.first { it.category == "GIFT:REDDIT" }
            assertEquals(3, redditStat.totalCount)
            assertEquals(3, redditStat.blockedCount)
            assertEquals(0, redditStat.workingRatePercent)
            assertTrue(redditStat.isConsistentlyFailing)

            val bingStat = stats.first { it.category == "SYNDICATE:BING_NEWS" }
            assertEquals(2, bingStat.totalCount)
            assertEquals(2, bingStat.successCount)
            assertEquals(100, bingStat.workingRatePercent)
            assertFalse(bingStat.isConsistentlyFailing)

            val jsonStr = repo.exportJsonReport(appVersion = "31.0", buildNumber = 31)
            val parsed = JSONObject(jsonStr)
            assertEquals("ZnepLinkCleaner", parsed.getString("app"))
            assertEquals("31.0", parsed.getString("appVersion"))
            assertEquals(5, parsed.getJSONObject("overview").getInt("totalRequestsLifetime"))
            assertEquals(1, parsed.getJSONArray("consistentlyFailingCategories").length())
            assertEquals(
                "GIFT:REDDIT",
                parsed.getJSONArray("consistentlyFailingCategories").getJSONObject(0).getString("category")
            )
            assertEquals(5, parsed.getJSONArray("requestLogs").length())

            val summaryText = repo.exportCondensedTextSummary(appVersion = "31.0", buildNumber = 31)
            assertTrue(summaryText.contains("CONSISTENTLY FAILING LOOKUPS"))
            assertTrue(summaryText.contains("GIFT:REDDIT"))
            assertTrue(summaryText.contains("SYNDICATE:BING_NEWS"))

            repo.clearAll()
            assertEquals(0, repo.totalLogCount.first())
            assertTrue(repo.categoryStats.first().isEmpty())
        } finally {
            db.close()
        }
    }
}
