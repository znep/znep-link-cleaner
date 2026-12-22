package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.cleaner.AccessRestrictionDetector
import com.example.cleaner.ArchiveLookupEngine
import com.example.cleaner.ArchiveShareFormatter
import com.example.cleaner.GiftLinkDiscoveryEngine
import com.example.cleaner.GiftPublisherRegistry
import com.example.cleaner.NetworkRequestOutcome
import com.example.cleaner.NetworkTraceEntry
import com.example.cleaner.NetworkTraceRecorder
import com.example.cleaner.SyndicatedReprintDiscoveryEngine
import com.example.data.AppDatabase
import com.example.data.BlueskyAuthResult
import com.example.data.BlueskyCredentialsStore
import com.example.data.NetworkCategoryCatalog
import com.example.data.NetworkCategoryStatEntity
import com.example.data.NetworkTelemetryRepository
import com.example.data.RedditAuthenticatedClient
import com.example.data.RedditAuthenticatedSession
import com.example.data.RedditProfileFetchResult
import com.example.model.AccessRestrictionType
import com.example.model.DetectionConfidence
import com.example.model.GiftSourceScanStatus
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
@Config(sdk = [36])
class TelemetryOptimizationsTest {

    @Test
    fun `archive timeouts are raised globally to 8s connect 15s read 22s call and canonical url is queried first`() {
        val (connectMs, readMs, callMs) = ArchiveLookupEngine.configuredTimeoutsMs()
        assertEquals(8_000, connectMs)
        assertEquals(15_000, readMs)
        assertEquals(22_000, callMs)

        // Query-bearing URL puts canonical stripped URL first and original URL second
        val queryUrl = "https://www.nytimes.com/2026/12/20/business/chip-exports.html?unlocked_article_code=1.ABC&smid=url-share"
        val order = ArchiveLookupEngine.buildArchiveQueryOrder(queryUrl)
        assertEquals(2, order.size)
        assertEquals("https://www.nytimes.com/2026/12/20/business/chip-exports.html", order[0])
        assertEquals(queryUrl, order[1])

        // Clean URL with no query returns single entry
        val cleanUrl = "https://www.nytimes.com/2026/12/20/business/chip-exports.html"
        assertEquals(listOf(cleanUrl), ArchiveLookupEngine.buildArchiveQueryOrder(cleanUrl))

        // Content-identifying query keys (?v=, ?id=) are preserved and not stripped
        val ytUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        assertEquals(listOf(ytUrl), ArchiveLookupEngine.buildArchiveQueryOrder(ytUrl))

        val idUrl = "https://news.example.com/article?id=99812"
        assertEquals(listOf(idUrl), ArchiveLookupEngine.buildArchiveQueryOrder(idUrl))
    }

    @Test
    fun `captcha detector rejects json xml and real editorial articles while catching genuine challenge gates`() {
        // 1. JSON payload containing "too many requests" / "one more step" must NEVER trigger HTML CAPTCHA detection
        val permaJson = """{"meta":{"limit":20,"total_count":1},"objects":[{"title":"One more step toward resilience after too many requests"}]}"""
        assertFalse(
            "JSON Content-Type must never be classified as HTML CAPTCHA",
            ArchiveLookupEngine.isCaptchaPage(permaJson, "application/json; charset=utf-8")
        )
        assertFalse(
            "JSON body shape must never be classified as HTML CAPTCHA even without Content-Type",
            ArchiveLookupEngine.isCaptchaPage(permaJson, null)
        )

        // 2. XML / RSS feed containing weak tokens must NEVER trigger HTML CAPTCHA detection
        val rssXml = """<?xml version="1.0"?><rss><channel><item><title>One more step for g-recaptcha security</title></item></channel></rss>"""
        assertFalse(ArchiveLookupEngine.isCaptchaPage(rssXml, "application/rss+xml"))
        assertFalse(ArchiveLookupEngine.isCaptchaPage(rssXml, null))

        // 3. Real multi-paragraph editorial article with embedded g-recaptcha / hcaptcha comment widget -> NOT a CAPTCHA
        val paragraph = (1..65).joinToString(" ") { "economics" }
        val realArticleWithWidget = """
            <html>
              <head>
                <title>Global Supply Chains Adapt to New Tariff Rules</title>
                <meta property="og:type" content="article" />
              </head>
              <body>
                <article>
                  <p>$paragraph</p>
                  <p>$paragraph</p>
                  <p>$paragraph</p>
                  <p>$paragraph</p>
                </article>
                <form class="newsletter"><div class="g-recaptcha" data-sitekey="abc"></div></form>
              </body>
            </html>
        """.trimIndent()
        assertFalse(
            "Real editorial article containing embedded reCAPTCHA widget must NOT be flagged as CAPTCHA",
            ArchiveLookupEngine.isCaptchaPage(realArticleWithWidget, "text/html; charset=utf-8")
        )

        // 4. Large >100KB HTML page with embedded g-recaptcha widget and article metadata -> NOT a CAPTCHA
        val largeHtml = buildString {
            append("<html><head><title>Long Feature Story</title><script type=\"application/ld+json\">{\"@type\":\"NewsArticle\"}</script></head><body>")
            append("<div>").append("x".repeat(105_000)).append("</div>")
            append("<div class=\"g-recaptcha\"></div></body></html>")
        }
        assertFalse(
            ">100KB HTML page with weak g-recaptcha marker must NOT be flagged as CAPTCHA",
            ArchiveLookupEngine.isCaptchaPage(largeHtml, "text/html")
        )

        // 5. Real Cloudflare cf-challenge interstitial -> TRUE
        val cfChallenge = """
            <html>
              <head><title>Just a moment...</title></head>
              <body><div class="cf-challenge">Checking your browser before accessing archive.ph</div></body>
            </html>
        """.trimIndent()
        assertTrue(
            "Cloudflare challenge interstitial must be flagged as CAPTCHA",
            ArchiveLookupEngine.isCaptchaPage(cfChallenge, "text/html; charset=utf-8")
        )

        // 6. Compact ~59KB archive.ph CAPTCHA gate without editorial paragraphs -> TRUE
        val archivePhCaptcha = buildString {
            append("<html><head><title>archive.ph</title></head><body>")
            append("<form action=\"/challenge\"><div class=\"g-recaptcha\" data-sitekey=\"xyz\"></div></form>")
            append("<!-- ").append("a".repeat(58_000)).append(" -->")
            append("</body></html>")
        }
        assertTrue(
            "Archive.ph ~59KB CAPTCHA gate without editorial prose must be flagged as CAPTCHA",
            ArchiveLookupEngine.isCaptchaPage(archivePhCaptcha, "text/html")
        )
    }

    @Test
    fun `bot wall title sanitizer rejects bloomberg robot and challenge titles while keeping valid headlines`() {
        assertNull(ArchiveShareFormatter.sanitizeTitle("Bloomberg - Are you a robot?"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("WSJ | Verify you are human"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("Just a moment... - Cloudflare"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("Access Denied | Financial Times"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("Pardon Our Interruption"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("Please enable JS and disable any ad blocker"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("403 Forbidden"))
        assertNull(ArchiveShareFormatter.sanitizeTitle("Too Many Requests"))

        assertEquals(
            "How AI Chips Are Reshaping Grid Demand",
            ArchiveShareFormatter.sanitizeTitle("How AI Chips Are Reshaping Grid Demand - Bloomberg")
        )
    }

    @Test
    fun `access restriction detector classifies http 401 and suppresses metadata extraction on error pages`() {
        val url = "https://www.bloomberg.com/news/articles/2026-12-20/grid-demand-surge"
        val offlineBase = AccessRestrictionDetector.assessOffline(url)

        val botWallHtml = """
            <html>
              <head>
                <title>Bloomberg - Are you a robot?</title>
                <meta property="og:title" content="Bloomberg - Are you a robot?" />
                <meta name="author" content="Security Team" />
                <meta property="article:published_time" content="2026-12-20T12:00:00Z" />
              </head>
              <body>
                <p>To continue, please click the box below to let us know you're not a robot.</p>
              </body>
            </html>
        """.trimIndent()

        // HTTP 401 on an unknown non-paywalled host -> ACCESS_BLOCKED / MEDIUM (or HIGH when offline paywalled)
        val unknownUrl = "https://example-independent.org/2026/12/20/grid-demand-surge"
        val unknownOffline = AccessRestrictionDetector.assessOffline(unknownUrl)
        val result401Unknown = AccessRestrictionDetector.analyzeHttpAndHtmlResponse(
            originalUrl = unknownUrl,
            statusCode = 401,
            finalUrl = unknownUrl,
            htmlBody = botWallHtml,
            offlineBase = unknownOffline
        )
        assertEquals(AccessRestrictionType.ACCESS_BLOCKED, result401Unknown.restrictionType)
        assertTrue(result401Unknown.signals.any { it.contains("HTTP 401") })
        assertNull("HTTP 401 error HTML must never leak detectedTitle", result401Unknown.detectedTitle)
        assertTrue("HTTP 401 error HTML must never leak authors", result401Unknown.detectedAuthors.isEmpty())
        assertNull("HTTP 401 error HTML must never leak lead text", result401Unknown.detectedLeadText)
        assertNull("HTTP 401 error HTML must never leak published date", result401Unknown.detectedPublishedDate)

        // HTTP 401 on a known paywalled publisher -> preserves PAYWALL with HIGH confidence and still suppresses error HTML metadata
        val result401Bloomberg = AccessRestrictionDetector.analyzeHttpAndHtmlResponse(
            originalUrl = url,
            statusCode = 401,
            finalUrl = url,
            htmlBody = botWallHtml,
            offlineBase = offlineBase
        )
        assertEquals(AccessRestrictionType.PAYWALL, result401Bloomberg.restrictionType)
        assertEquals(DetectionConfidence.HIGH, result401Bloomberg.confidence)
        assertTrue(result401Bloomberg.signals.any { it.contains("HTTP 401") })
        assertNull(result401Bloomberg.detectedTitle)

        // HTTP 403 / 429 / 503 with otherwise normal-looking title also suppress metadata extraction
        val misleadingErrorHtml = "<html><head><title>Some Error Page Title That Looks Normal</title></head><body><p>Access temporarily blocked by perimeter rules.</p></body></html>"
        for (errorCode in listOf(401, 403, 429, 503)) {
            val res = AccessRestrictionDetector.analyzeHttpAndHtmlResponse(
                originalUrl = unknownUrl,
                statusCode = errorCode,
                finalUrl = unknownUrl,
                htmlBody = misleadingErrorHtml,
                offlineBase = unknownOffline
            )
            assertNull("HTTP $errorCode must suppress detectedTitle", res.detectedTitle)
        }
    }

    @Test
    fun `google news encrypted token detector distinguishes encrypted vs legacy decodable urls`() {
        // Modern encrypted CBMi... AU_yqL token (cannot be offline-decoded to an https:// URL)
        val encryptedGoogleNewsUrl =
            "https://news.google.com/rss/articles/CBMiogFBVV95cUxQVzR0UXN6V0x5dFJxZ2J3U2t4Z1h4U0N3M0p0VWt6V0x5dFJxZ2J3?oc=5"
        assertTrue(
            "Encrypted AU_yqL Google News article URL must be detected so redirect chasing is skipped",
            SyndicatedReprintDiscoveryEngine.isEncryptedGoogleNewsArticleUrl(encryptedGoogleNewsUrl)
        )

        // Legacy decodable CBMi... token embedding a real target URL
        val targetUrl = "https://www.chronline.com/stories/secret-planning-amazon-data-centers,413768"
        val payloadBytes = byteArrayOf(0x08, 0x13, 0x22, targetUrl.length.toByte()) + targetUrl.toByteArray(Charsets.UTF_8)
        val encodedArticleId = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes)
        val legacyGoogleNewsUrl = "https://news.google.com/rss/articles/$encodedArticleId?oc=5"
        assertFalse(
            "Legacy decodable Google News article URL must NOT be flagged as encrypted",
            SyndicatedReprintDiscoveryEngine.isEncryptedGoogleNewsArticleUrl(legacyGoogleNewsUrl)
        )

        // Non-Google-News URL returns false
        assertFalse(SyndicatedReprintDiscoveryEngine.isEncryptedGoogleNewsArticleUrl(targetUrl))
    }

    @Test
    fun `duckduckgo http 202 bot challenge classifies as RATE_LIMITED`() {
        assertEquals(
            NetworkRequestOutcome.RATE_LIMITED,
            NetworkTraceRecorder.classifyOutcome(statusCode = 202, note = "bot challenge (HTTP 202)")
        )
        assertEquals(
            NetworkRequestOutcome.RATE_LIMITED,
            NetworkTraceRecorder.classifyOutcome(statusCode = 202, note = "DuckDuckGo bot challenge")
        )
    }

    @Test
    fun `auth telemetry categories resolve friendly display names dynamically including historical rows`() = runBlocking {
        val bskyAuth = NetworkCategoryCatalog.resolve("GIFT:BSKY_AUTH")
        assertEquals("Bluesky Session Auth", bskyAuth.displayName)
        assertEquals("Gift Links", bskyAuth.groupName)

        val redditAuth = NetworkCategoryCatalog.resolve("GIFT:REDDIT_AUTH")
        assertEquals("Reddit Session Auth", redditAuth.displayName)
        assertEquals("Gift Links", redditAuth.groupName)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.networkTelemetryDao()
            // Insert legacy/stale pre-v38 row where displayName was still raw category code and groupName was "Other"
            dao.upsertCategoryStat(
                NetworkCategoryStatEntity(
                    category = "GIFT:BSKY_AUTH",
                    displayName = "GIFT:BSKY_AUTH",
                    groupName = "Other",
                    totalCount = 4,
                    successCount = 4,
                    lastStatusCode = 200,
                    lastOutcome = NetworkRequestOutcome.SUCCESS.name
                )
            )
            dao.upsertCategoryStat(
                NetworkCategoryStatEntity(
                    category = "GIFT:REDDIT_AUTH",
                    displayName = "GIFT:REDDIT_AUTH",
                    groupName = "Other",
                    totalCount = 2,
                    successCount = 2,
                    lastStatusCode = 200,
                    lastOutcome = NetworkRequestOutcome.SUCCESS.name
                )
            )

            val repo = NetworkTelemetryRepository(dao)
            val json = JSONObject(repo.exportJsonReport(appVersion = "38.0", buildNumber = 38))
            val categories = json.getJSONArray("categorySummaries")
            val resolvedMap = mutableMapOf<String, Pair<String, String>>()
            for (i in 0 until categories.length()) {
                val obj = categories.getJSONObject(i)
                resolvedMap[obj.getString("category")] =
                    obj.getString("displayName") to obj.getString("group")
            }
            assertEquals("Bluesky Session Auth" to "Gift Links", resolvedMap["GIFT:BSKY_AUTH"])
            assertEquals("Reddit Session Auth" to "Gift Links", resolvedMap["GIFT:REDDIT_AUTH"])

            val summary = repo.exportCondensedTextSummary(appVersion = "38.0", buildNumber = 38)
            assertTrue(summary.contains("Bluesky Session Auth"))
            assertTrue(summary.contains("Reddit Session Auth"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `reddit gift discovery defaults directly to old reddit html with zero fetchJson calls`() = runBlocking {
        val target = "https://www.wsj.com/tech/ai/example-ai-story-98ab76cd"
        val profile = GiftPublisherRegistry.findProfileForUrl(target)!!

        var jsonCallCount = 0
        val htmlCalls = mutableListOf<String>()

        val mockSearchHtml = """
            <div class="search-result search-result-link">
              <a class="search-title" href="$target">Example AI Story</a>
              <a class="search-comments" href="https://old.reddit.com/r/technology/comments/t987/example_ai_story/">15 comments</a>
            </div>
        """.trimIndent()
        val mockThreadHtml = """
            <div class="comment">
              <div class="usertext-body">
                <p>Free read: <a href="$target?st=aBc123&amp;reflink=share">WSJ Gift</a></p>
              </div>
            </div>
        """.trimIndent()

        val client = object : RedditAuthenticatedClient {
            override val isMultiProfileSupported = true
            override val isSignedIn = true
            override val signedInUsername = "test_reader"
            override suspend fun <T> withAuthenticatedSession(block: suspend (RedditAuthenticatedSession) -> T): T {
                return block(object : RedditAuthenticatedSession {
                    override suspend fun fetchJson(url: String, maxBytes: Long): RedditProfileFetchResult {
                        jsonCallCount++
                        return RedditProfileFetchResult(403, "Forbidden", "text/html", 10L)
                    }

                    override suspend fun loadPageHtml(url: String, maxBytes: Long): RedditProfileFetchResult {
                        htmlCalls.add(url)
                        return if (url.contains("/search?")) {
                            RedditProfileFetchResult(200, mockSearchHtml, "text/html", 50L)
                        } else {
                            RedditProfileFetchResult(200, mockThreadHtml, "text/html", 40L)
                        }
                    }
                })
            }

            override fun markSessionExpired(reason: String) {}
        }

        val (report, candidates) = GiftLinkDiscoveryEngine.searchReddit(
            targetUrl = target,
            profile = profile,
            detectedTitle = "Example AI Story",
            redditClient = client
        )

        assertEquals("v38.0 must make zero .json calls to Reddit", 0, jsonCallCount)
        assertEquals(2, htmlCalls.size)
        assertTrue(htmlCalls[0].startsWith("https://old.reddit.com/search?"))
        assertEquals("https://old.reddit.com/r/technology/comments/t987/example_ai_story/?sort=top&limit=50", htmlCalls[1])
        assertEquals(GiftSourceScanStatus.FOUND, report.status)
        assertEquals(1, candidates.size)
        assertEquals("$target?st=aBc123", candidates.first().giftUrl)
        assertTrue(report.traceEntries.all { it.note?.contains("mode:html") == true })
    }

    @Test
    fun `bluesky credentials store persists encrypted jwt across restarts refreshes on expiry or forceRefresh and wipes on clear`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_bsky_jwt_cache_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        // Deterministic reversible test cipher to validate encrypted persistence without hardware Keystore
        val fakeCrypto = object : BlueskyCredentialsStore.SecretCrypto {
            override fun encrypt(plaintext: String): Pair<String, String> {
                val encoded = Base64.getEncoder().encodeToString("ENC:$plaintext".toByteArray(Charsets.UTF_8))
                return encoded to "TEST_IV_1234"
            }

            override fun decrypt(ciphertextB64: String, ivB64: String): String? {
                if (ivB64 != "TEST_IV_1234") return null
                val decoded = String(Base64.getDecoder().decode(ciphertextB64), Charsets.UTF_8)
                return if (decoded.startsWith("ENC:")) decoded.removePrefix("ENC:") else null
            }
        }

        var fakeClockMs = 1_766_000_000_000L
        var createSessionCalls = 0
        val sessionCreator: suspend (String, String) -> BlueskyAuthResult = { handle, _ ->
            createSessionCalls++
            BlueskyAuthResult(
                success = true,
                resolvedHandle = handle,
                accessJwt = "jwt_token_v$createSessionCalls",
                message = "Authenticated"
            )
        }

        // 1. Initial verifyAndSave calls createSession once and stores encrypted JWT
        val store1 = BlueskyCredentialsStore(
            prefs = prefs,
            crypto = fakeCrypto,
            clockMs = { fakeClockMs },
            sessionCreator = sessionCreator
        )
        val saveRes = store1.verifyAndSave("alice.bsky.social", "abcd-efgh-ijkl-mnop")
        assertTrue(saveRes.success)
        assertEquals(1, createSessionCalls)
        assertEquals("jwt_token_v1", store1.getValidAccessJwt())
        assertEquals(1, createSessionCalls)

        // Plaintext JWT must never be stored directly in SharedPreferences
        val rawStoredValues = prefs.all.values.joinToString("|")
        assertFalse("Persisted JWT must be encrypted at rest", rawStoredValues.contains("jwt_token_v1"))

        // 2. Simulated app restart (brand new BlueskyCredentialsStore reading same SharedPreferences) reuses JWT with 0 network calls
        fakeClockMs += 10 * 60 * 1000L // +10 minutes (well within 45-minute TTL)
        val store2 = BlueskyCredentialsStore(
            prefs = prefs,
            crypto = fakeCrypto,
            clockMs = { fakeClockMs },
            sessionCreator = sessionCreator
        )
        assertTrue(store2.hasCredentials())
        assertEquals("jwt_token_v1", store2.getValidAccessJwt())
        assertEquals("Restarted store must hydrate encrypted JWT without calling createSession", 1, createSessionCalls)

        // 3. forceRefresh = true (e.g., HTTP 401 retry) invalidates cached JWT and fetches a fresh one
        assertEquals("jwt_token_v2", store2.getValidAccessJwt(forceRefresh = true))
        assertEquals(2, createSessionCalls)

        // 4. Advance past 45-minute TTL and simulate another restart -> automatically re-authenticates
        fakeClockMs += BlueskyCredentialsStore.SESSION_TTL_MS + 60_000L
        val store3 = BlueskyCredentialsStore(
            prefs = prefs,
            crypto = fakeCrypto,
            clockMs = { fakeClockMs },
            sessionCreator = sessionCreator
        )
        assertEquals("jwt_token_v3", store3.getValidAccessJwt())
        assertEquals(3, createSessionCalls)

        // 5. clearCredentials wipes both credentials and persisted encrypted JWT
        store3.clearCredentials()
        assertFalse(store3.hasCredentials())
        assertNull(store3.getValidAccessJwt())
        assertTrue("All encrypted prefs keys must be cleared", prefs.all.isEmpty())
    }
}
