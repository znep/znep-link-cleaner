package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.cleaner.LinkCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ZnepLinkCleaner", appName)
    }

    @Test
    fun `strip utm parameters from marketing link`() {
        val input = "https://example.com/article?utm_source=twitter&utm_medium=social&utm_campaign=launch"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://example.com/article", result.cleanedUrl)
        assertEquals(3, result.strippedParams.size)
    }

    @Test
    fun `strip facebook fbclid and mibextid`() {
        val input = "https://example.com/shop?id=123&fbclid=IwAR123456789&mibextid=ZbWKwL"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://example.com/shop?id=123", result.cleanedUrl)
        assertTrue(result.strippedParams.any { it.key == "fbclid" })
        assertTrue(result.strippedParams.any { it.key == "mibextid" })
    }

    @Test
    fun `unwrap facebook link shim and clean destination`() {
        val input = "https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.com%2Fstory%3Futm_source%3Dfb&h=AT1234"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://example.com/story", result.cleanedUrl)
        assertTrue(result.strippedParams.any { it.key == "utm_source" })
    }

    @Test
    fun `strip tiktok share parameters`() {
        val input = "https://www.tiktok.com/@creator/video/7345678901234567890?_r=1&_t=8Wxyz&is_from_webapp=1&sender_device=pc&share_app_id=1233&share_link_id=abc123xyz"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://www.tiktok.com/@creator/video/7345678901234567890", result.cleanedUrl)
        assertTrue(result.strippedParams.any { it.key == "_r" })
        assertTrue(result.strippedParams.any { it.key == "_t" })
        assertTrue(result.strippedParams.any { it.key == "share_link_id" })
    }

    @Test
    fun `strip youtube si tracking while keeping video parameter`() {
        val input = "https://youtu.be/dQw4w9WgXcQ?si=abcdef12345&feature=share"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", result.cleanedUrl)
        assertTrue(result.strippedParams.any { it.key == "si" })
    }

    @Test
    fun `clean embedded link in message text`() {
        val input = "Hey check this out: https://example.com/post?utm_source=slack it is awesome!"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://example.com/post", result.cleanedUrl)
        assertEquals("Hey check this out: https://example.com/post it is awesome!", result.cleanedText)
        assertFalse(result.isEntireTextReplaced)
    }

    @Test
    fun `identify facebook share links correctly`() {
        assertTrue(com.example.cleaner.FacebookWebViewExpander.isFacebookShareLink("https://www.facebook.com/share/p/18V4XJ9abc/?mibextid=wwXIfr"))
        assertTrue(com.example.cleaner.FacebookWebViewExpander.isFacebookShareLink("https://facebook.com/share/r/7ZkX9abc/"))
        assertTrue(com.example.cleaner.FacebookWebViewExpander.isFacebookShareLink("https://m.facebook.com/share/v/8YwP2xyz/"))
        assertFalse(com.example.cleaner.FacebookWebViewExpander.isFacebookShareLink("https://facebook.com/zuck/posts/12345"))
    }

    @Test
    fun `facebook share link purges query trackers and triggers red warning when webview disabled`() = kotlinx.coroutines.runBlocking {
        val input = "https://www.facebook.com/share/p/18V4XJ9abc/?mibextid=wwXIfr"
        val result = LinkCleaner.cleanTextAsync(input, context = null, enableFacebookWebView = false)
        assertEquals("https://www.facebook.com/share/p/18V4XJ9abc/", result.cleanedUrl)
        assertEquals(com.example.model.ExpansionWarningType.RED_FACEBOOK_FAILED, result.warningType)
        assertTrue(result.strippedParams.any { it.key == "mibextid" })
    }

    @Test
    fun `strip instagram exln and related meta trackers`() {
        val input = "https://www.instagram.com/reel/C3_test/?igsh=MTNmeXFuZzF3ejJveA==&exln=MTNmeXFuZzF3ejJveA==&obrf=1&vrfl=abc"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://www.instagram.com/reel/C3_test/", result.cleanedUrl)
        assertTrue(result.strippedParams.any { it.key == "exln" })
        assertTrue(result.strippedParams.any { it.key == "igsh" })
        assertTrue(result.strippedParams.any { it.key == "obrf" })
        assertTrue(result.strippedParams.any { it.key == "vrfl" })
    }

    @Test
    fun `strip threads xmt and slof trackers`() {
        val input = "https://www.threads.net/@user/post/DFxyz123/?xmt=AQG1234567890&slof=1"
        val result = LinkCleaner.cleanText(input)
        assertEquals("https://www.threads.net/@user/post/DFxyz123/", result.cleanedUrl)
        assertTrue(result.strippedParams.any { it.key == "xmt" })
        assertTrue(result.strippedParams.any { it.key == "slof" })
    }

    @Test
    fun `strip reddit shrid and tiktok u_code`() {
        val redditInput = "https://www.reddit.com/r/androiddev/comments/12345/awesome_tool/?shrid=abc12345&share_id=def678"
        val redditResult = LinkCleaner.cleanText(redditInput)
        assertEquals("https://www.reddit.com/r/androiddev/comments/12345/awesome_tool/", redditResult.cleanedUrl)
        assertTrue(redditResult.strippedParams.any { it.key == "shrid" })

        val tiktokInput = "https://www.tiktok.com/@creator/video/987654321?u_code=d8f7e6d5&preview_pb=0&ttclid=E_1234"
        val tiktokResult = LinkCleaner.cleanText(tiktokInput)
        assertEquals("https://www.tiktok.com/@creator/video/987654321", tiktokResult.cleanedUrl)
        assertTrue(tiktokResult.strippedParams.any { it.key == "u_code" })
        assertTrue(tiktokResult.strippedParams.any { it.key == "ttclid" })
    }

    @Test
    fun `block SSRF private and loopback IPs and non-http schemes`() {
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("127.0.0.1"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("10.0.0.1"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("172.16.5.4"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("192.168.1.1"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("169.254.169.254"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("localhost"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("router.local"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("[::1]"))
        assertFalse(com.example.cleaner.UrlSecurityValidator.isPrivateOrLoopbackHost("example.com"))

        // Offline shim attempting to redirect to private LAN IP or javascript: URI must be blocked
        val ssrfShim = "https://l.facebook.com/l.php?u=http%3A%2F%2F169.254.169.254%2Flatest%2Fmeta-data%2F"
        val ssrfResult = LinkCleaner.cleanText(ssrfShim)
        assertEquals(com.example.model.ExpansionWarningType.RED_SECURITY_BLOCKED, ssrfResult.warningType)
        assertTrue(ssrfResult.securityAdvisories.any { it.code == "BLOCKED_UNSAFE_REDIRECT" })

        val jsShim = "https://www.google.com/url?q=javascript%3Aalert(1)"
        val jsResult = LinkCleaner.cleanText(jsShim)
        assertEquals(com.example.model.ExpansionWarningType.RED_SECURITY_BLOCKED, jsResult.warningType)
    }

    @Test
    fun `strip user@host credentials and detect homograph and apk phishing risks`() {
        val spoofInput = "https://google.com:login@evil-phish.example.com/update.apk?utm_source=phish"
        val spoofResult = LinkCleaner.cleanText(spoofInput)
        assertEquals("https://evil-phish.example.com/update.apk", spoofResult.cleanedUrl)
        assertTrue(spoofResult.strippedParams.any { it.key == "userInfo@" })
        assertTrue(spoofResult.securityAdvisories.any { it.code == "EMBEDDED_CREDENTIALS_SPOOF" })
        assertTrue(spoofResult.securityAdvisories.any { it.code == "EXECUTABLE_DOWNLOAD_RISK" })

        val homographInput = "http://xn--pple-43d.com/login?fbclid=123"
        val homographResult = LinkCleaner.cleanText(homographInput)
        assertEquals("http://xn--pple-43d.com/login", homographResult.cleanedUrl)
        assertTrue(homographResult.securityAdvisories.any { it.code == "IDN_HOMOGRAPH_RISK" })
        assertTrue(homographResult.securityAdvisories.any { it.code == "CLEARTEXT_HTTP" })
    }

    @Test
    fun `enforce Facebook WebView HTTPS domain sandbox and Offline-Only mode`() = kotlinx.coroutines.runBlocking {
        assertTrue(com.example.cleaner.UrlSecurityValidator.isAllowedFacebookWebViewUrl("https://www.facebook.com/share/p/18V4XJ9abc/"))
        assertTrue(com.example.cleaner.UrlSecurityValidator.isAllowedFacebookWebViewUrl("https://m.facebook.com/story.php?story_fbid=123&id=456"))
        assertFalse(com.example.cleaner.UrlSecurityValidator.isAllowedFacebookWebViewUrl("http://www.facebook.com/share/p/18V4XJ9abc/"))
        assertFalse(com.example.cleaner.UrlSecurityValidator.isAllowedFacebookWebViewUrl("https://evil-site.com/share/p/18V4XJ9abc/"))
        assertFalse(com.example.cleaner.UrlSecurityValidator.isAllowedFacebookWebViewUrl("file:///android_asset/exploit.html"))

        val shortlink = "https://bit.ly/3xyzabc?utm_source=test"
        val offlineResult = LinkCleaner.cleanTextAsync(shortlink, offlineOnlyMode = true)
        assertTrue(offlineResult.isOfflineDeferredShortlink)
        assertEquals(com.example.model.ExpansionWarningType.ORANGE_UNEXPANDED_SHORTLINK, offlineResult.warningType)
        assertEquals("https://bit.ly/3xyzabc", offlineResult.cleanedUrl)
    }

    @Test
    fun `detect unchanged clean links vs modified links`() {
        val cleanInput = "https://znep.com/projects/linkcleaner"
        val cleanRes = LinkCleaner.cleanText(cleanInput)
        assertTrue(cleanRes.isUnchanged)
        assertEquals(cleanInput, cleanRes.cleanedUrl)
        assertEquals(0, cleanRes.bytesSaved)

        val dirtyInput = "https://znep.com/projects/linkcleaner?utm_source=newsletter"
        val dirtyRes = LinkCleaner.cleanText(dirtyInput)
        assertFalse(dirtyRes.isUnchanged)
        assertEquals("https://znep.com/projects/linkcleaner", dirtyRes.cleanedUrl)
    }

    @Test
    fun `unwrap Google AMP cache and condense Amazon ASIN paths with hop trace`() {
        val ampInput = "https://www-theverge-com.cdn.ampproject.org/v/s/www.theverge.com/2026/11/02/tech-news/amp?utm_source=twitter&amp=1"
        val ampRes = LinkCleaner.cleanText(ampInput)
        assertEquals("https://www.theverge.com/2026/11/02/tech-news", ampRes.cleanedUrl)
        assertFalse(ampRes.isUnchanged)
        assertTrue(ampRes.redirectHops.size >= 2)
        assertEquals("AMP Cache Unwrap", ampRes.redirectHops.last().mechanism)

        val amznInput = "https://www.amazon.com/Apple-AirPods-Wireless-Earbuds-Charging/dp/B08N5WRWNW/ref=sr_1_1?crid=289EHQ99W&keywords=airpods"
        val amznRes = LinkCleaner.cleanText(amznInput)
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW", amznRes.cleanedUrl)
        assertFalse(amznRes.isUnchanged)
        assertTrue(amznRes.strippedParams.any { it.key == "amazon_path_slug" })
    }

    @Test
    fun `decode facebook native_post base64 deep link and strip wtsid tracker`() {
        val fbDeepLink = "fb://native_post/UzpfSTEwMDA2NTU0MDM4NTAxOToxNDMzNTc5NTM1NTAzMzc5OjE0MzM1Nzk1MzU1MDMzNzk=?wtsid=wt_0DfZb2qGHBljgYsBz"
        val extracted = com.example.cleaner.FacebookWebViewExpander.extractPermalinkFromFacebookDeepLink(
            fbDeepLink,
            preserveQuery = true
        )
        assertEquals(
            "https://www.facebook.com/100065540385019/posts/1433579535503379?wtsid=wt_0DfZb2qGHBljgYsBz",
            extracted
        )

        val cleaned = LinkCleaner.cleanText(fbDeepLink)
        assertEquals("https://www.facebook.com/100065540385019/posts/1433579535503379", cleaned.cleanedUrl)
        assertTrue(cleaned.strippedParams.any { it.key == "wtsid" })
        assertEquals(com.example.model.ExpansionWarningType.NONE, cleaned.warningType)
    }

    @Test
    fun `detect partial scheme selections like https and handle ACTION_PROCESS_TEXT gracefully`() {
        assertTrue(LinkCleaner.isPartialUrlSelection("https"))
        assertTrue(LinkCleaner.isPartialUrlSelection("http"))
        assertTrue(LinkCleaner.isPartialUrlSelection("https:"))
        assertTrue(LinkCleaner.isPartialUrlSelection("https://"))
        assertTrue(LinkCleaner.isPartialUrlSelection("fb://"))
        assertTrue(LinkCleaner.isPartialUrlSelection("www."))
        assertFalse(LinkCleaner.isPartialUrlSelection("https://example.com?utm_source=test"))
        assertFalse(LinkCleaner.isPartialUrlSelection("hello world"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Zlc", context.getString(R.string.process_text_label))
        assertEquals("Zlc Clean", context.getString(R.string.link_handler_label))

        // Partial "https" selection in ACTION_PROCESS_TEXT should cancel in-place replacement, show Toast, and finish immediately
        val partialIntent = android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, "https")
            putExtra(android.content.Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        }
        org.robolectric.Robolectric.buildActivity(MainActivity::class.java, partialIntent).use { controller ->
            controller.create()
            val activity = controller.get()
            assertTrue(activity.isFinishing)
            val shadowActivity = org.robolectric.Shadows.shadowOf(activity)
            assertEquals(android.app.Activity.RESULT_CANCELED, shadowActivity.resultCode)
            val toastText = org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
            assertTrue(toastText != null && toastText.contains("Only 'https' was selected"))
        }

        // Complete URL selection in editable ACTION_PROCESS_TEXT should return RESULT_OK with cleaned URL
        val fullUrlIntent = android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/html"
            putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, "https://example.com/page?utm_source=newsletter&fbclid=123")
            putExtra(android.content.Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        }
        org.robolectric.Robolectric.buildActivity(MainActivity::class.java, fullUrlIntent).use { controller ->
            controller.create()
            val activity = controller.get()
            assertTrue(activity.isFinishing)
            val shadowActivity = org.robolectric.Shadows.shadowOf(activity)
            assertEquals(android.app.Activity.RESULT_OK, shadowActivity.resultCode)
            assertEquals(
                "https://example.com/page",
                shadowActivity.resultIntent.getStringExtra(android.content.Intent.EXTRA_PROCESS_TEXT)
            )
        }
    }

    @Test
    fun `detect and clean reddit opaque s share links and preserve comment thread paths`() {
        val subredditShare = "https://www.reddit.com/r/Seattle/s/XXXXXXXXXX"
        val userShare = "https://www.reddit.com/u/spez/s/YYYYYYYYYY"
        val userFullShare = "https://old.reddit.com/user/SeattleMod/s/ZZZZZZZZZZ/"
        val canonicalPost = "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/"

        assertTrue(com.example.cleaner.UrlExpander.isRedditOpaqueShareLink(subredditShare))
        assertTrue(com.example.cleaner.UrlExpander.isRedditOpaqueShareLink(userShare))
        assertTrue(com.example.cleaner.UrlExpander.isRedditOpaqueShareLink(userFullShare))
        assertFalse(com.example.cleaner.UrlExpander.isRedditOpaqueShareLink(canonicalPost))

        assertTrue(com.example.cleaner.UrlExpander.shouldExpand(subredditShare))
        assertTrue(com.example.cleaner.UrlExpander.shouldExpand(userShare))
        assertTrue(com.example.cleaner.UrlExpander.isOpaqueShortener(subredditShare))
        assertTrue(com.example.cleaner.UrlExpander.isOpaqueShortener(userShare))
        assertFalse(com.example.cleaner.UrlExpander.shouldExpand(canonicalPost))

        // Verify HTML canonical fallback extraction for Reddit /s/ pages returning 200 HTML
        val mockHtml = """
            <html><head>
            <link rel="canonical" href="https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/?%24deep_link=true&amp;correlation_id=9f8e7d6c-5b4a-3210&amp;ref=share&amp;ref_source=link" />
            </head></html>
        """.trimIndent()
        val extractedCanonical = com.example.cleaner.UrlExpander.extractCanonicalFromHtmlBody(subredditShare, mockHtml)
        assertEquals(
            "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/?%24deep_link=true&correlation_id=9f8e7d6c-5b4a-3210&ref=share&ref_source=link",
            extractedCanonical
        )

        // Verify post permalink after /s/ redirect strips all Reddit & Branch.io deep-link telemetry
        val redirectedPostUrl =
            "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/?%24deep_link=true&correlation_id=9f8e7d6c-5b4a-3210&ref=share&ref_campaign=share_button&ref_source=link&share_id=XyZ987654&shrid=ab12cd34&_branch_match_id=123456789&utm_source=share&utm_medium=android_app"
        val cleanedPost = LinkCleaner.cleanText(redirectedPostUrl)
        assertEquals(
            "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/",
            cleanedPost.cleanedUrl
        )
        assertTrue(cleanedPost.strippedParams.any { it.key == "\$deep_link" })
        assertTrue(cleanedPost.strippedParams.any { it.key == "correlation_id" })
        assertTrue(cleanedPost.strippedParams.any { it.key == "ref" })
        assertTrue(cleanedPost.strippedParams.any { it.key == "ref_source" })
        assertTrue(cleanedPost.strippedParams.any { it.key == "_branch_match_id" })

        // Verify comment thread permalink preserves readable path + comment ID while stripping tracking params
        val redirectedCommentUrl =
            "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/k9xyz12/?%24deep_link=true&correlation_id=11223344&ref=share&ref_source=link&share_id=abc999&utm_name=androidcss"
        val cleanedComment = LinkCleaner.cleanText(redirectedCommentUrl)
        assertEquals(
            "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/k9xyz12/",
            cleanedComment.cleanedUrl
        )
    }

    @Test
    fun `detect paywalled publishers offline and analyze live HTTP and HTML paywall or region-lock signals`() {
        val nytArticle = "https://www.nytimes.com/2026/11/10/technology/ai-chips-energy-grid.html"
        val offlineNyt = com.example.cleaner.AccessRestrictionDetector.assessOffline(nytArticle, offlineOnlyMode = true)
        assertTrue(offlineNyt.isRestricted)
        assertEquals(com.example.model.AccessRestrictionType.PAYWALL, offlineNyt.restrictionType)
        assertEquals(com.example.model.DetectionConfidence.OFFLINE_LIKELY, offlineNyt.confidence)
        assertTrue(offlineNyt.signals.any { it.contains("The New York Times") })

        // Bare homepage should not falsely flag offline
        val nytHome = com.example.cleaner.AccessRestrictionDetector.assessOffline("https://www.nytimes.com/", offlineOnlyMode = true)
        assertFalse(nytHome.isRestricted)

        // Live HTTP 451 + geo-block HTML should detect REGION_LOCKED with HIGH confidence
        val baseNone = com.example.cleaner.AccessRestrictionDetector.assessOffline("https://example-news.com/story/123")
        val geoResult = com.example.cleaner.AccessRestrictionDetector.analyzeHttpAndHtmlResponse(
            originalUrl = "https://example-news.com/story/123",
            statusCode = 451,
            finalUrl = "https://example-news.com/story/123",
            htmlBody = "<html><head><title>451 Unavailable For Legal Reasons</title></head><body>This content is not available in your region.</body></html>",
            offlineBase = baseNone
        )
        assertEquals(com.example.model.AccessRestrictionType.REGION_LOCKED, geoResult.restrictionType)
        assertEquals(com.example.model.DetectionConfidence.HIGH, geoResult.confidence)
        assertTrue(geoResult.signals.any { it.contains("451") })
        assertEquals(null, geoResult.detectedTitle) // Generic error title rejected

        // JSON-LD isAccessibleForFree=false + Piano script + valid og:title
        val jsonLdHtml = """
            <html><head>
            <meta property="og:title" content="Inside the Next Wave of Chip Manufacturing - Financial Times" />
            <script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":false,"headline":"Inside the Next Wave of Chip Manufacturing"}</script>
            <script src="https://cdn.tinypass.com/api/tinypass.min.js"></script>
            </head><body><p>Subscribe to continue reading.</p></body></html>
        """.trimIndent()
        val paywallResult = com.example.cleaner.AccessRestrictionDetector.analyzeHttpAndHtmlResponse(
            originalUrl = "https://www.ft.com/content/8a9f21c0-3b4e",
            statusCode = 200,
            finalUrl = "https://www.ft.com/content/8a9f21c0-3b4e",
            htmlBody = jsonLdHtml,
            offlineBase = com.example.cleaner.AccessRestrictionDetector.assessOffline("https://www.ft.com/content/8a9f21c0-3b4e")
        )
        assertEquals(com.example.model.AccessRestrictionType.PAYWALL, paywallResult.restrictionType)
        assertEquals(com.example.model.DetectionConfidence.HIGH, paywallResult.confidence)
        assertEquals("Inside the Next Wave of Chip Manufacturing", paywallResult.detectedTitle)
        assertTrue(paywallResult.signals.any { it.contains("JSON-LD") })
    }

    @Test
    fun `format archive clipboard bundle with paywall label and conditional title based on URL representation`() {
        val opaqueFtUrl = "https://www.ft.com/content/8a9f21c0-3b4e"
        val waybackFtUrl = "https://web.archive.org/web/20261112000000/$opaqueFtUrl"
        val opaqueTitle = "Inside the Next Wave of Chip Manufacturing"

        assertFalse(com.example.cleaner.ArchiveShareFormatter.isTitleRepresentedInUrl(opaqueTitle, opaqueFtUrl))
        val opaqueBundle = com.example.cleaner.ArchiveShareFormatter.formatClipboardBundle(
            originalUrl = opaqueFtUrl,
            archiveUrl = waybackFtUrl,
            providerName = "Wayback Machine",
            restrictionType = com.example.model.AccessRestrictionType.PAYWALL,
            title = opaqueTitle
        )
        assertEquals(
            "Inside the Next Wave of Chip Manufacturing\n" +
                "Original (Paywalled): $opaqueFtUrl\n" +
                "Archive (Wayback Machine): $waybackFtUrl",
            opaqueBundle
        )

        // When URL slug already conveys the title, omit the redundant title line
        val descriptiveUrl = "https://www.nytimes.com/2026/11/10/technology/ai-chips-energy-grid.html"
        val descriptiveTitle = "AI Chips and the Energy Grid"
        assertTrue(com.example.cleaner.ArchiveShareFormatter.isTitleRepresentedInUrl(descriptiveTitle, descriptiveUrl))
        val descriptiveBundle = com.example.cleaner.ArchiveShareFormatter.formatClipboardBundle(
            originalUrl = descriptiveUrl,
            archiveUrl = "https://archive.ph/AbCdE",
            providerName = "Archive.today",
            restrictionType = com.example.model.AccessRestrictionType.PAYWALL,
            title = descriptiveTitle
        )
        assertEquals(
            "Original (Paywalled): $descriptiveUrl\n" +
                "Archive (Archive.today): https://archive.ph/AbCdE",
            descriptiveBundle
        )

        // Region-locked label formatting
        val regionBundle = com.example.cleaner.ArchiveShareFormatter.formatClipboardBundle(
            originalUrl = "https://news.example.com/a/99182",
            archiveUrl = "https://perma.cc/W5MF-N9EV",
            providerName = "Perma.cc",
            restrictionType = com.example.model.AccessRestrictionType.REGION_LOCKED,
            title = "European Privacy Law Ruling Explained"
        )
        assertTrue(regionBundle.startsWith("European Privacy Law Ruling Explained\nOriginal (Region-Locked): "))
    }

    @Test
    fun `parse archive API payloads and validate full article vs paywalled stub vs CAPTCHA`() {
        val cdxJson = """
            [
              ["timestamp","original","statuscode","mimetype","length"],
              ["20261101100000","https://www.ft.com/content/8a9f21c0","200","text/html","800"],
              ["20261112143000","https://www.ft.com/content/8a9f21c0","200","text/html","24500"]
            ]
        """.trimIndent()
        val wayback = com.example.cleaner.ArchiveLookupEngine.parseWaybackCdxJson(cdxJson)
        assertEquals("20261112143000", wayback?.timestamp)
        assertEquals("2026-11-12", wayback?.formattedDate)
        assertEquals("https://web.archive.org/web/20261112143000/https://www.ft.com/content/8a9f21c0", wayback?.viewerUrl)

        val permaJson = """
            {
              "objects": [
                {
                  "guid": "W5MF-N9EV",
                  "url": "https://www.ft.com/content/8a9f21c0",
                  "creation_timestamp": "2026-11-12T10:15:00Z",
                  "title": "Inside Chip Manufacturing | Financial Times"
                }
              ]
            }
        """.trimIndent()
        val perma = com.example.cleaner.ArchiveLookupEngine.parsePermaCcJson(permaJson, "https://ft.com/content/8a9f21c0")
        assertEquals("https://perma.cc/W5MF-N9EV", perma?.archiveUrl)
        assertEquals("Inside Chip Manufacturing", perma?.title)

        val ghostHtml = """<html><body><a href="/archive/xYz123">Snapshot</a></body></html>"""
        assertEquals(
            "https://ghostarchive.org/archive/xYz123",
            com.example.cleaner.ArchiveLookupEngine.parseGhostarchiveSearchHtml(ghostHtml)
        )

        // Stage 2 heuristic: full article (>= 4 editorial <p> paragraphs totaling >= 250 words) -> VERIFIED_FULL_ARTICLE
        val paragraphText = (1..60).joinToString(" ") { "journalism" }
        val multiParagraphBody = (1..5).joinToString("\n") { "<p>$paragraphText</p>" }
        val fullEval = com.example.cleaner.ArchiveLookupEngine.evaluateArchivedHtml(
            "<html><head><title>Deep Investigative Report</title></head><body><article>$multiParagraphBody</article></body></html>"
        )
        assertEquals(com.example.model.ArchiveValidationStatus.VERIFIED_FULL_ARTICLE, fullEval.status)
        assertEquals("Deep Investigative Report", fullEval.extractedTitle)

        // Stage 2 heuristic: FT.com Wayback barrier page with heavy <nav>/<footer> chrome + pricing table + teaser <p> MUST fail as SNAPSHOT_PARTIAL_OR_PAYWALLED
        val bigNavMenu = (1..350).joinToString(" ") { "<a href='/section'>Markets World Tech Opinion</a>" }
        val ftBarrierHtml = """
            <html>
            <head>
              <title>Global Chip Supply Shifts | Financial Times</title>
              <script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":false}</script>
            </head>
            <body>
              <header><nav>$bigNavMenu</nav></header>
              <main>
                <div class="o-barrier barrier-grid" data-trackable="barrier">
                  <h2>Try unlimited access</h2>
                  <p>Subscribe to unlock this article and read the full Financial Times coverage today across web and app.</p>
                  <div class="offer-card">
                    <p>Standard Digital includes complete access to global reporting, markets analysis, newsletters and mobile alerts for subscribers.</p>
                    <p>Premium Digital includes Lex column, curated digests, team tools, and unlimited access to exclusive financial insights.</p>
                  </div>
                </div>
                <p>Semiconductor executives said supply chains are shifting rapidly across Asia and Europe as demand rises for next-generation servers.</p>
              </main>
              <footer><p>Financial Times and its journalism are subject to a self-regulation regime under the FT Editorial Code of Practice.</p></footer>
            </body>
            </html>
        """.trimIndent()
        val ftEval = com.example.cleaner.ArchiveLookupEngine.evaluateArchivedHtml(ftBarrierHtml)
        assertEquals(com.example.model.ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED, ftEval.status)
        assertEquals("Global Chip Supply Shifts", ftEval.extractedTitle)

        // Confirmed paywalled snapshots must be demoted out of primary actionable cards
        val demotedCandidate = com.example.model.ArchiveCandidate(
            provider = com.example.model.ArchiveProvider.WAYBACK_MACHINE,
            archiveUrl = "https://web.archive.org/web/20261112143000/https://www.ft.com/content/8a9f21c0",
            validationStatus = ftEval.status,
            statusDetail = ftEval.detail
        )
        assertTrue(demotedCandidate.isPaywalledSnapshot)
        assertFalse(demotedCandidate.isActionable)

        // Multi-capture Wayback CDX parsing returns up to 2 distinct-digest captures newest-first
        val multiDigestCdx = """
            [
              ["timestamp","original","statuscode","mimetype","length","digest"],
              ["20261001090000","https://www.ft.com/content/8a9f21c0","200","text/html","28000","DIGEST_OLDER"],
              ["20261110120000","https://www.ft.com/content/8a9f21c0","200","text/html","24500","DIGEST_NEW"],
              ["20261112143000","https://www.ft.com/content/8a9f21c0","200","text/html","24500","DIGEST_NEW"]
            ]
        """.trimIndent()
        val distinctCaptures = com.example.cleaner.ArchiveLookupEngine.parseWaybackCdxCaptures(multiDigestCdx)
        assertEquals(2, distinctCaptures.size)
        assertEquals("20261112143000", distinctCaptures[0].timestamp)
        assertEquals("20261001090000", distinctCaptures[1].timestamp)

        // Stage 2 heuristic: short paywalled stub -> SNAPSHOT_PARTIAL_OR_PAYWALLED
        val stubEval = com.example.cleaner.ArchiveLookupEngine.evaluateArchivedHtml(
            "<html><body><p>Subscribe to continue reading this exclusive article.</p></body></html>"
        )
        assertEquals(com.example.model.ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED, stubEval.status)

        // Stage 2 heuristic: CAPTCHA wall -> UNVALIDATED_CAPTCHA_OR_LOOKUP
        val captchaEval = com.example.cleaner.ArchiveLookupEngine.evaluateArchivedHtml(
            "<html><head><title>Just a moment...</title></head><body><div class='cf-challenge'>Verify you are human</div></body></html>"
        )
        assertEquals(com.example.model.ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP, captchaEval.status)

        // Trust rank ordering invariant
        val ranks = com.example.model.ArchiveProvider.entries.map { it.trustRank }
        assertEquals(listOf(1, 2, 3, 4), ranks)
    }

    @Test
    fun `strip nytimes smtyp tracking param while preserving unlocked gift article token`() {
        val nytReported = "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html?smtyp=cur"
        val cleaned = LinkCleaner.cleanText(nytReported)
        assertEquals(
            "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html",
            cleaned.cleanedUrl
        )
        assertTrue(cleaned.strippedParams.any { it.key == "smtyp" })
        assertFalse(cleaned.isUnchanged)

        val nytGift = "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html?unlocked_article_code=1.ABC.xyz&smid=url-share&smtyp=cur&smprod=nytcore-android&emc=edit_nn"
        val cleanedGift = LinkCleaner.cleanText(nytGift)
        assertEquals(
            "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html?unlocked_article_code=1.ABC.xyz",
            cleanedGift.cleanedUrl
        )
        assertTrue(cleanedGift.strippedParams.any { it.key == "smtyp" })
        assertTrue(cleanedGift.strippedParams.any { it.key == "smprod" })
        assertTrue(cleanedGift.strippedParams.any { it.key == "emc" })
    }

    @Test
    fun `build canonical query-stripped fallback for archive lookups while preserving content query keys`() {
        assertEquals(
            "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html",
            com.example.cleaner.ArchiveLookupEngine.buildQueryStrippedFallback(
                "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html?smtyp=cur"
            )
        )
        assertEquals(
            null,
            com.example.cleaner.ArchiveLookupEngine.buildQueryStrippedFallback(
                "https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html"
            )
        )
        assertEquals(
            null,
            com.example.cleaner.ArchiveLookupEngine.buildQueryStrippedFallback(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
            )
        )
        assertEquals(
            null,
            com.example.cleaner.ArchiveLookupEngine.buildQueryStrippedFallback(
                "https://news.example.com/article?id=99812"
            )
        )
    }

    @Test
    fun `evaluate archive today truncated CSS head and unlocked NYT gateway-content accurately`() {
        // Large inline CSS head truncated before editorial body -> SNAPSHOT_UNVERIFIED (not false paywall)
        val cssHeadOnly = "<html><head><title>Refugee Policy Shift</title><style>" +
            ".a{color:red}".repeat(200) +
            "</style></head><body><div class='header'>Header</div>"
        val truncatedEval = com.example.cleaner.ArchiveLookupEngine.evaluateArchivedHtml(
            html = cssHeadOnly,
            wasTruncated = true
        )
        assertEquals(com.example.model.ArchiveValidationStatus.SNAPSHOT_UNVERIFIED, truncatedEval.status)
        assertTrue(truncatedEval.detectedFlags.any { it.contains("truncated") })

        // Unlocked NYT archive.today snapshot containing residual gateway-content wrapper + >= 6 editorial <p> paragraphs & >= 380 words
        val nytParagraph = (1..70).joinToString(" ") { "correspondent" }
        val unlockedNytHtml = """
            <html>
            <head><title>Trump Refugee Policy in South Africa - The New York Times</title></head>
            <body>
              <div id="gateway-content"></div>
              <article>
                ${(1..7).joinToString("\n") { "<p>$nytParagraph</p>" }}
              </article>
            </body>
            </html>
        """.trimIndent()
        val unlockedEval = com.example.cleaner.ArchiveLookupEngine.evaluateArchivedHtml(unlockedNytHtml)
        assertEquals(com.example.model.ArchiveValidationStatus.VERIFIED_FULL_ARTICLE, unlockedEval.status)
        assertTrue(unlockedEval.editorialParagraphCount >= 6)
        assertTrue(unlockedEval.wordCount >= 380)
    }

    @Test
    fun `record format and clear condensed network trace entries`() {
        com.example.cleaner.NetworkTraceRecorder.clear()
        val e1 = com.example.cleaner.NetworkTraceRecorder.record(
            category = "ARCHIVE:ARCHIVE_TODAY",
            method = "GET",
            url = "https://archive.today/newest/https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html",
            statusCode = 302,
            durationMs = 142,
            locationHeader = "https://archive.ph/XyZ99",
            note = "hop 1"
        )
        assertEquals(1, com.example.cleaner.NetworkTraceRecorder.snapshot().size)
        assertEquals("ARCHIVE:ARCHIVE_TODAY", e1.category)

        val exported = com.example.cleaner.NetworkTraceRecorder.exportCondensedText(
            appVersion = "27.0",
            buildNumber = 27
        )
        assertTrue(exported.contains("ZnepLinkCleaner v27.0 (Build 27)"))
        assertTrue(exported.contains("ARCHIVE:ARCHIVE_TODAY"))
        assertTrue(exported.contains("-> HTTP 302"))
        assertTrue(exported.contains("loc=https://archive.ph/XyZ99"))

        com.example.cleaner.NetworkTraceRecorder.clear()
        assertEquals(0, com.example.cleaner.NetworkTraceRecorder.snapshot().size)
    }

    @Test
    fun `verify full release notes history completeness and prompts`() {
        val releases = com.example.model.ReleaseHistory.RELEASES
        assertEquals(37, releases.size)
        assertEquals("37.0", releases.first().version)
        assertEquals("1.0.0", releases.last().version)
        assertEquals("https://github.com/znep/znep-link-cleaner", com.example.model.ReleaseHistory.GITHUB_REPO_URL)
        assertTrue(releases.all { it.highlights.isNotEmpty() })
        assertTrue(releases.all { it.userPrompt.isNotBlank() })
        assertTrue(com.example.model.ReleaseHistory.VIBE_CODED_POC_NOTICE.contains("VIBE-CODED PROOF OF CONCEPT"))

        // Verify MIT-0 in-app LicenseInfo constants
        assertEquals("MIT-0", com.example.model.LicenseInfo.SPDX_ID)
        assertTrue(com.example.model.LicenseInfo.VERBATIM_MIT_0_TEXT.contains("MIT No Attribution"))
        assertTrue(com.example.model.LicenseInfo.VERBATIM_MIT_0_TEXT.contains("WITHOUT WARRANTY OF ANY KIND"))
        assertTrue(com.example.model.LicenseInfo.AI_AUTHORSHIP_NOTICE.contains("vibe-coded proof of concept"))
        assertTrue(com.example.model.LicenseInfo.BRAND_RESERVATION_NOTICE.contains("ZnepLinkCleaner"))
        assertTrue(com.example.model.LicenseInfo.formattedClipboardText().contains("TRADEMARK & BRAND RESERVATION"))

        // Verify linked GitHub files (README.md, CHANGELOG.md, LICENSE, NOTICE) and published portal files stay in sync
        val rootDir = java.io.File("..").canonicalFile
        val licenseFile = java.io.File(rootDir, "LICENSE")
        if (licenseFile.exists()) {
            val licenseText = licenseFile.readText()
            assertTrue("Root LICENSE must be canonical MIT No Attribution", licenseText.startsWith("MIT No Attribution"))
            assertTrue("Root LICENSE must contain AS IS warranty disclaimer", licenseText.contains("PROVIDED \"AS IS\""))
        }
        val noticeFile = java.io.File(rootDir, "NOTICE")
        if (noticeFile.exists()) {
            val noticeText = noticeFile.readText()
            assertTrue("NOTICE must clarify AI-authorship provenance", noticeText.contains("AI-AUTHORSHIP"))
            assertTrue("NOTICE must reserve ZnepLinkCleaner brand", noticeText.contains("ZnepLinkCleaner") && noticeText.contains("znep.com"))
        }

        val syncFiles = listOf(
            java.io.File(rootDir, "README.md"),
            java.io.File(rootDir, "CHANGELOG.md"),
            java.io.File(rootDir, "download_portal/index.html"),
            java.io.File(rootDir, "download_portal/repo.html")
        )
        for (file in syncFiles) {
            if (file.exists()) {
                val content = file.readText()
                assertTrue(
                    "File ${file.name} is missing public GitHub repository URL",
                    content.contains("https://github.com/znep/znep-link-cleaner")
                )
                assertTrue(
                    "File ${file.name} is missing MIT-0 license reference",
                    content.contains("MIT-0")
                )
                for (release in releases) {
                    assertTrue(
                        "File ${file.name} is missing version ${release.version}",
                        content.contains(release.version)
                    )
                }
            }
        }
    }

    @Test
    fun `verify WCAG AA contrast ratios across Light and Dark theme and semantic color pairs`() {
        fun contrastRatio(fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color): Double {
            fun linearize(c: Float): Double =
                if (c <= 0.03928f) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
            fun luminance(color: androidx.compose.ui.graphics.Color): Double =
                0.2126 * linearize(color.red) + 0.7152 * linearize(color.green) + 0.0722 * linearize(color.blue)
            val l1 = luminance(fg)
            val l2 = luminance(bg)
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }

        fun assertAccessible(label: String, fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color, minRatio: Double = 4.5) {
            val ratio = contrastRatio(fg, bg)
            assertTrue("$label contrast ratio %.2f is below %.1f:1".format(ratio, minRatio), ratio >= minRatio)
        }

        val themes = listOf(
            Triple("Light", com.example.ui.theme.LightColorScheme, com.example.ui.theme.LightCyberColors),
            Triple("Dark", com.example.ui.theme.DarkColorScheme, com.example.ui.theme.DarkCyberColors)
        )
        for ((name, scheme, cyber) in themes) {
            assertAccessible("$name onSurface/surface", scheme.onSurface, scheme.surface)
            assertAccessible("$name onSurfaceVariant/surface", scheme.onSurfaceVariant, scheme.surface)
            assertAccessible("$name onSurfaceVariant/surfaceVariant", scheme.onSurfaceVariant, scheme.surfaceVariant)
            assertAccessible("$name primary/surface", scheme.primary, scheme.surface)
            assertAccessible("$name secondary/surface", scheme.secondary, scheme.surface)
            assertAccessible("$name tertiary/surface", scheme.tertiary, scheme.surface)
            assertAccessible("$name onPrimary/primary", scheme.onPrimary, scheme.primary)
            assertAccessible("$name onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer)
            assertAccessible("$name onSecondaryContainer/secondaryContainer", scheme.onSecondaryContainer, scheme.secondaryContainer)
            assertAccessible("$name error/surface", scheme.error, scheme.surface)

            assertAccessible("$name successText/surface", cyber.successText, scheme.surface)
            assertAccessible("$name warningText/surface", cyber.warningText, scheme.surface)
            assertAccessible("$name dangerText/surface", cyber.dangerText, scheme.surface)
            assertAccessible("$name infoText/surface", cyber.infoText, scheme.surface)
            assertAccessible("$name successText/surfaceVariant", cyber.successText, scheme.surfaceVariant)
            assertAccessible("$name warningText/surfaceVariant", cyber.warningText, scheme.surfaceVariant)
            assertAccessible("$name dangerText/surfaceVariant", cyber.dangerText, scheme.surfaceVariant)
            assertAccessible("$name onSuccessBadge/successBadgeBg", cyber.onSuccessBadge, cyber.successBadgeBg)
            assertAccessible("$name onWarningBadge/warningBadgeBg", cyber.onWarningBadge, cyber.warningBadgeBg)
            assertAccessible("$name onDangerBadge/dangerBadgeBg", cyber.onDangerBadge, cyber.dangerBadgeBg)
            assertAccessible("$name onSuccessCallout/successCalloutBg", cyber.onSuccessCallout, cyber.successCalloutBg)
            assertAccessible("$name onWarningCallout/warningCalloutBg", cyber.onWarningCallout, cyber.warningCalloutBg)
            assertAccessible("$name onDangerCallout/dangerCalloutBg", cyber.onDangerCallout, cyber.dangerCalloutBg)
            assertAccessible("$name onSuccessButton/successButtonBg", cyber.onSuccessButton, cyber.successButtonBg)
        }
    }

    @Test
    fun `strip instagram knvt and all non-img_index query params on instagram media paths plus new cross-platform trackers`() {
        // 1. Instagram Reel link with knvt and future unknown 4-letter rotating tokens
        val reelInput = "https://www.instagram.com/reel/DC123456789/?igsh=MTNmeXFuZzF3ejJveA==&knvt=MTNmeXFuZzF3ejJveA==&zzqx=future_rot_token"
        val reelResult = LinkCleaner.cleanText(reelInput)
        assertEquals("https://www.instagram.com/reel/DC123456789/", reelResult.cleanedUrl)
        assertTrue(reelResult.strippedParams.any { it.key == "knvt" })
        assertTrue(reelResult.strippedParams.any { it.key == "igsh" })
        assertTrue(reelResult.strippedParams.any { it.key == "zzqx" })

        // 2. Instagram multi-image carousel post preserves img_index while stripping knvt, ig_rid, funlid, and unknown tokens
        val carouselInput = "https://www.instagram.com/p/C9CarouselXYZ/?img_index=3&igsh=abc&knvt=xyz&ig_rid=12345&funlid=999&qwer=1"
        val carouselResult = LinkCleaner.cleanText(carouselInput)
        assertEquals("https://www.instagram.com/p/C9CarouselXYZ/?img_index=3", carouselResult.cleanedUrl)
        assertTrue(carouselResult.strippedParams.any { it.key == "knvt" })
        assertTrue(carouselResult.strippedParams.any { it.key == "ig_rid" })
        assertTrue(carouselResult.strippedParams.any { it.key == "funlid" })
        assertTrue(carouselResult.strippedParams.any { it.key == "qwer" })
        assertFalse(carouselResult.strippedParams.any { it.key == "img_index" })

        // 3. Meta Threads threads.com domain parity
        val threadsComInput = "https://www.threads.com/@user/post/DFxyz123/?xmt=AQG1234567890&slof=1"
        val threadsComResult = LinkCleaner.cleanText(threadsComInput)
        assertEquals("https://www.threads.com/@user/post/DFxyz123/", threadsComResult.cleanedUrl)
        assertTrue(threadsComResult.strippedParams.any { it.key == "xmt" })
        assertTrue(threadsComResult.strippedParams.any { it.key == "slof" })

        // 4. TikTok, YouTube, and Spotify share parameters
        val tiktokShare = "https://www.tiktok.com/@user/video/7400000000000?is_copy_url=1&is_from_webapp=v1&enter_from=fyp&social_share_type=0&timestamp=1730000000&user_id=12345"
        val tiktokResult = LinkCleaner.cleanText(tiktokShare)
        assertEquals("https://www.tiktok.com/@user/video/7400000000000", tiktokResult.cleanedUrl)
        assertTrue(tiktokResult.strippedParams.any { it.key == "is_copy_url" })
        assertTrue(tiktokResult.strippedParams.any { it.key == "enter_from" })
        assertTrue(tiktokResult.strippedParams.any { it.key == "timestamp" })

        val ytInput = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&ab_channel=RickAstleyVEVO&attr_tag=xyz123"
        val ytResult = LinkCleaner.cleanText(ytInput)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ytResult.cleanedUrl)
        assertTrue(ytResult.strippedParams.any { it.key == "ab_channel" })
        assertTrue(ytResult.strippedParams.any { it.key == "attr_tag" })

        val spotifyInput = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123&pt=def456&pi=u-789xyz&dl_branch=1"
        val spotifyResult = LinkCleaner.cleanText(spotifyInput)
        assertEquals("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", spotifyResult.cleanedUrl)
        assertTrue(spotifyResult.strippedParams.any { it.key == "pt" })
        assertTrue(spotifyResult.strippedParams.any { it.key == "pi" })
        assertTrue(spotifyResult.strippedParams.any { it.key == "dl_branch" })

        // 5. Google Search copy-link telemetry and Ad Click IDs
        val googleSearchInput = "https://www.google.com/search?q=kotlin%20compose&sca_esv=12345&sxsrf=ADLYWII&ei=abc&ved=2ahUKEwj&uact=5"
        val googleSearchResult = LinkCleaner.cleanText(googleSearchInput)
        assertEquals("https://www.google.com/search?q=kotlin%20compose", googleSearchResult.cleanedUrl)
        assertTrue(googleSearchResult.strippedParams.any { it.key == "ved" })
        assertTrue(googleSearchResult.strippedParams.any { it.key == "sxsrf" })

        val adClickInput = "https://shop.example.com/item?id=42&epik=dj0yJnU9&sccid=snap123&ndclid=next123&tblci=tab123&_kx=klaviyo123&guccounter=1"
        val adClickResult = LinkCleaner.cleanText(adClickInput)
        assertEquals("https://shop.example.com/item?id=42", adClickResult.cleanedUrl)
        assertTrue(adClickResult.strippedParams.any { it.key == "epik" })
        assertTrue(adClickResult.strippedParams.any { it.key == "sccid" })
        assertTrue(adClickResult.strippedParams.any { it.key == "tblci" })
        assertTrue(adClickResult.strippedParams.any { it.key == "_kx" })
        assertTrue(adClickResult.strippedParams.any { it.key == "guccounter" })

        // Short host-scoped params (like pt, pi, ei) must NOT be stripped on arbitrary non-matching hosts
        val unrelatedHostInput = "https://recipes.example.com/bake?pt=15&pi=2&ei=normal"
        val unrelatedResult = LinkCleaner.cleanText(unrelatedHostInput)
        assertEquals("https://recipes.example.com/bake?pt=15&pi=2&ei=normal", unrelatedResult.cleanedUrl)
    }

    @Test
    fun `link cleaner preserves publisher gift tokens even in strict mode while stripping share trackers`() {
        val nytGift = "https://www.nytimes.com/2026/04/12/technology/ai-chips.html?unlocked_article_code=1.ABC.xyz987&smid=url-share&utm_source=bsky"
        val nytCleaned = LinkCleaner.cleanSingleUrl(nytGift, keepAmazonAffiliate = false, strictMode = true)
        assertTrue(nytCleaned.cleanedUrl.contains("unlocked_article_code=1.ABC.xyz987"))
        assertFalse(nytCleaned.cleanedUrl.contains("smid="))
        assertFalse(nytCleaned.cleanedUrl.contains("utm_source="))

        val wapoGift = "https://www.washingtonpost.com/technology/2026/04/12/chips/?pwapi_token=eyJ0eXAiOiJKV1Qi&wpisrc=nl_tech&utm_campaign=share"
        val wapoCleaned = LinkCleaner.cleanSingleUrl(wapoGift, keepAmazonAffiliate = false, strictMode = true)
        assertTrue("pwapi_token must survive strict mode", wapoCleaned.cleanedUrl.contains("pwapi_token=eyJ0eXAiOiJKV1Qi"))
        assertFalse(wapoCleaned.cleanedUrl.contains("wpisrc="))
        assertFalse(wapoCleaned.cleanedUrl.contains("utm_campaign="))

        val wsjGift = "https://www.wsj.com/tech/ai-story-abc123?st=XyZ789&reflink=desktopwebshare_permalink&mod=hp_lead_pos1"
        val wsjCleaned = LinkCleaner.cleanSingleUrl(wsjGift, keepAmazonAffiliate = false, strictMode = true)
        assertTrue("WSJ st token must survive strict mode", wsjCleaned.cleanedUrl.contains("st=XyZ789"))
        assertFalse(wsjCleaned.cleanedUrl.contains("reflink="))
        assertFalse(wsjCleaned.cleanedUrl.contains("mod="))

        // AccessRestrictionDetector should detect gift-supported publishers and recognize already-gifted links
        val lockedNyt = com.example.cleaner.AccessRestrictionDetector.assessOffline(
            "https://www.nytimes.com/2026/04/12/technology/ai-chips.html"
        )
        assertTrue(lockedNyt.supportsGiftLinks)
        assertFalse(lockedNyt.alreadyHasGiftToken)
        assertEquals("The New York Times", lockedNyt.giftPublisherName)

        val unlockedNyt = com.example.cleaner.AccessRestrictionDetector.assessOffline(nytCleaned.cleanedUrl)
        assertTrue(unlockedNyt.supportsGiftLinks)
        assertTrue(unlockedNyt.alreadyHasGiftToken)
        assertEquals("unlocked_article_code", unlockedNyt.detectedGiftParam)
    }

    @Test
    fun `gift publisher registry enforces exact article matching and rejects lookalike phishing domains`() {
        val target = "https://www.nytimes.com/2026/04/12/technology/ai-chips.html"
        val profile = com.example.cleaner.GiftPublisherRegistry.findProfileForUrl(target)
        assertNotNull(profile)

        val validGift = "https://www.nytimes.com/2026/04/12/technology/ai-chips.html?unlocked_article_code=1.ABC.999"
        val wrongArticleGift = "https://www.nytimes.com/2026/04/12/technology/other-story.html?unlocked_article_code=1.ABC.999"
        val phishingLookalike = "https://nytimes.com.evil.example/2026/04/12/technology/ai-chips.html?unlocked_article_code=1.ABC.999"
        val noTokenUrl = "https://www.nytimes.com/2026/04/12/technology/ai-chips.html?smid=url-share"

        assertEquals("unlocked_article_code", com.example.cleaner.GiftPublisherRegistry.detectGiftSignature(validGift, profile!!))
        assertNull(com.example.cleaner.GiftPublisherRegistry.detectGiftSignature(noTokenUrl, profile))
        assertTrue(com.example.cleaner.GiftPublisherRegistry.matchesTargetArticle(validGift, target, profile))
        assertFalse(com.example.cleaner.GiftPublisherRegistry.matchesTargetArticle(wrongArticleGift, target, profile))
        assertFalse(com.example.cleaner.GiftPublisherRegistry.matchesTargetArticle(phishingLookalike, target, profile))

        val handoffs = com.example.cleaner.GiftPublisherRegistry.buildWebSearchHandoffLinks(target, profile, "AI Chips Story")
        assertEquals(4, handoffs.size)
        assertTrue(handoffs.any { it.url.startsWith("https://bsky.app/search?q=") })
        assertTrue(handoffs.any { it.url.startsWith("https://www.reddit.com/search/?q=") })
        assertTrue(handoffs.any { it.url.startsWith("https://www.google.com/search?q=") })
        assertTrue(handoffs.any { it.url.startsWith("https://duckduckgo.com/?q=") })
    }

    @Test
    fun `gift link discovery parses bluesky hn reddit json and classifies expired vs unlocked html`() {
        val bskyJson = """
            {
              "posts": [
                {
                  "uri": "at://did:plc:abc/app.bsky.feed.post/3ktest123",
                  "author": { "handle": "alice.bsky.social" },
                  "record": {
                    "text": "Gift link to the NYT piece!",
                    "createdAt": "2026-04-12T18:22:00.000Z",
                    "facets": [
                      {
                        "features": [
                          { "uri": "https://www.nytimes.com/2026/04/12/technology/ai-chips.html?unlocked_article_code=1.BSKY.111&smid=url-share" }
                        ]
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val bskyMentions = com.example.cleaner.GiftLinkDiscoveryEngine.parseBlueskyPostsJson(bskyJson)
        assertEquals(1, bskyMentions.size)
        assertEquals("@alice.bsky.social", bskyMentions.first().authorLabel)
        assertEquals("https://bsky.app/profile/alice.bsky.social/post/3ktest123", bskyMentions.first().sourcePostUrl)
        assertTrue(bskyMentions.first().candidateUrls.first().contains("unlocked_article_code=1.BSKY.111"))

        val hnJson = """
            {
              "hits": [
                {
                  "objectID": "41234567",
                  "author": "pgfan",
                  "created_at": "2026-04-12T19:00:00Z",
                  "comment_text": "Here is a gift link: https:&#x2F;&#x2F;www.nytimes.com&#x2F;2026&#x2F;04&#x2F;12&#x2F;technology&#x2F;ai-chips.html?unlocked_article_code=1.HN.222&amp;smid=url-share"
                }
              ]
            }
        """.trimIndent()
        val hnMentions = com.example.cleaner.GiftLinkDiscoveryEngine.parseHackerNewsHitsJson(hnJson)
        assertEquals(1, hnMentions.size)
        assertEquals("https://news.ycombinator.com/item?id=41234567", hnMentions.first().sourcePostUrl)
        assertTrue(hnMentions.first().candidateUrls.first().contains("unlocked_article_code=1.HN.222"))

        val redditCommentsJson = """
            [
              { "data": { "children": [] } },
              {
                "data": {
                  "children": [
                    {
                      "kind": "t1",
                      "data": {
                        "subreddit": "technology",
                        "permalink": "/r/technology/comments/abc/title/def/",
                        "body": "Gift article: https://www.nytimes.com/2026/04/12/technology/ai-chips.html?unlocked_article_code=1.REDDIT.333"
                      }
                    }
                  ]
                }
              }
            ]
        """.trimIndent()
        val redditMentions = com.example.cleaner.GiftLinkDiscoveryEngine.parseRedditCommentsJson(
            redditCommentsJson,
            "/r/technology/comments/abc/title/"
        )
        assertEquals(1, redditMentions.size)
        assertEquals("r/technology", redditMentions.first().authorLabel)
        assertTrue(redditMentions.first().candidateUrls.first().contains("unlocked_article_code=1.REDDIT.333"))

        // HTML verification: expired gift link vs unlocked full article
        val expiredHtml = "<html><head><title>NYT</title></head><body><div>This gift article has expired. Subscribe to continue reading.</div></body></html>"
        val expiredEval = com.example.cleaner.GiftLinkDiscoveryEngine.evaluateGiftHtml(expiredHtml)
        assertEquals(com.example.model.GiftValidationStatus.EXPIRED_OR_LOCKED, expiredEval.status)

        val unlockedHtml = buildString {
            append("<html><head><title>Next-Gen Optical Chips</title></head><body><article>")
            for (idx in 1..10) {
                append(
                    "<p>Section $idx: Engineers across major semiconductor foundries reported substantial architectural gains in next-generation optical interconnects during conference session $idx, highlighting measurable reductions in thermal throttling across dense multi-rack clusters.</p>"
                )
            }
            append("</article></body></html>")
        }
        val unlockedEval = com.example.cleaner.GiftLinkDiscoveryEngine.evaluateGiftHtml(unlockedHtml)
        assertEquals(com.example.model.GiftValidationStatus.VERIFIED_UNLOCKED, unlockedEval.status)
        assertTrue(unlockedEval.editorialParagraphCount >= 4)
    }

    @Test
    fun `amazon product page allowlist strips mobile share and kms params while preserving seller offers and optional affiliate tags`() {
        // 1. Exact user-reported Amazon Android app share link with lv, rsd, edk (AWS KMS), social_share, channelId, plpRedirect
        val rawAmazonAppShare = "https://www.amazon.com/dp/B0B9NNWXVP?lv=shuf&rsd=r7UOWVCNM2mU%2FTt1ks%2BEbJoD83rvADXvHY4Lb0th9In%2FWPRBVZdBQv5NIxIihQVdvuCt8BJiQY2brsmtJCD6Kee8wPywoUarfI3Zm7Qt%2BiJ%2FCQRSSYcizg5d1MsjNslnLQ%3D%3D&edk=AQIDAHi1lw%2FM8UbbSMD9ScOOFEmBMHMthHeEhqDaQYPJUAX3jQFpveorYAsChlvynqfLCNzTAAAAfjB8BgkqhkiG9w0BBwagbzBtAgEAMGgGCSqGSIb3DQEHATAeBglghkgBZQMEAS4wEQQMMBm3KFsL%2FK1oNCgfAgEQgDsARBFGm9kF7vc%2BvPswIjznh5YKj81P8MdeOkVHHQrrLUY9Rn1GYDsDlJzJPVABNP63CLT84EvO%2FkjhVg%3D%3D&social_share=cm_sw_r_apan_dp_KYB0TVEKPC1ZC30V8P5Q&channelId=704&plpRedirect=mhFallback"
        val cleanedShare = LinkCleaner.cleanText(rawAmazonAppShare)
        assertEquals("https://www.amazon.com/dp/B0B9NNWXVP", cleanedShare.cleanedUrl)
        assertFalse(cleanedShare.isUnchanged)
        val strippedKeys = cleanedShare.strippedParams.map { it.key }.toSet()
        assertTrue(strippedKeys.containsAll(setOf("lv", "rsd", "edk", "social_share", "channelId", "plpRedirect")))
        val edkBadge = cleanedShare.strippedParams.first { it.key == "edk" }
        assertEquals("Amazon", edkBadge.category)
        assertTrue(edkBadge.description.contains("KMS", ignoreCase = true))

        // 2. Allowlist strips unseen/future Amazon params while preserving seller-offer selectors (smid, m, aod)
        val sellerLink = "https://www.amazon.com/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER&m=A2L77EE7U53NWQ&aod=1&social_share=cm_sw_r_apan_dp_TEST&future_unknown_param=xyz&th=1&psc=1"
        val cleanedSeller = LinkCleaner.cleanText(sellerLink)
        assertEquals("https://www.amazon.com/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER&m=A2L77EE7U53NWQ&aod=1", cleanedSeller.cleanedUrl)
        assertTrue(cleanedSeller.strippedParams.any { it.key == "future_unknown_param" })
        assertTrue(cleanedSeller.strippedParams.any { it.key == "th" })
        assertFalse(cleanedSeller.strippedParams.any { it.key == "smid" || it.key == "m" || it.key == "aod" })

        // 3. Affiliate tag opt-in works alongside seller-offer preservation
        val affiliateAndSeller = "https://www.amazon.com/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER&tag=mycreator-20&linkCode=ll1&lv=shuf"
        val strippedAffiliate = LinkCleaner.cleanText(affiliateAndSeller, keepAmazonAffiliate = false)
        assertEquals("https://www.amazon.com/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER", strippedAffiliate.cleanedUrl)
        val keptAffiliate = LinkCleaner.cleanText(affiliateAndSeller, keepAmazonAffiliate = true)
        assertEquals("https://www.amazon.com/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER&tag=mycreator-20&linkCode=ll1", keptAffiliate.cleanedUrl)

        // 4. Non-product Amazon search URLs keep functional query params and smid while stripping trackers
        val amazonSearch = "https://www.amazon.com/s?k=wireless+headphones&smid=ATVPDKIKX0DER&crid=12345&lv=shuf&social_share=abc"
        val cleanedSearch = LinkCleaner.cleanText(amazonSearch)
        assertTrue(cleanedSearch.cleanedUrl.contains("k=wireless"))
        assertTrue(cleanedSearch.cleanedUrl.contains("smid=ATVPDKIKX0DER"))
        assertFalse(cleanedSearch.cleanedUrl.contains("crid="))
        assertFalse(cleanedSearch.cleanedUrl.contains("lv="))
        assertFalse(cleanedSearch.cleanedUrl.contains("social_share="))

        // 5. Regional Amazon subdomains (www.amazon.ca, www.amazon.co.jp) & mobile /gp/aw/d/<ASIN>
        val caMobile = "https://www.amazon.ca/gp/aw/d/B0B9NNWXVP?social_share=cm_sw_r_apan_dp_CA&plpRedirect=mhFallback&smid=A3DWYIK6Y9EEQB"
        val cleanedCa = LinkCleaner.cleanText(caMobile)
        assertEquals("https://www.amazon.ca/dp/B0B9NNWXVP?smid=A3DWYIK6Y9EEQB", cleanedCa.cleanedUrl)

        val jpProduct = "https://www.amazon.co.jp/dp/B0B9NNWXVP?lv=shuf&channelId=704&unknown_jp=1"
        val cleanedJp = LinkCleaner.cleanText(jpProduct)
        assertEquals("https://www.amazon.co.jp/dp/B0B9NNWXVP", cleanedJp.cleanedUrl)

        // 6. Host isolation: NYT still strips smid, and unrelated domains preserve lv/rsd/edk/channelId/plpRedirect
        val nytUrl = "https://www.nytimes.com/2026/12/14/tech/story.html?smid=nytcore-android-share"
        assertEquals("https://www.nytimes.com/2026/12/14/tech/story.html", LinkCleaner.cleanText(nytUrl).cleanedUrl)

        val unrelatedUrl = "https://example.org/dashboard?lv=grid&rsd=2026&edk=public&channelId=42&plpRedirect=false"
        assertEquals(unrelatedUrl, LinkCleaner.cleanText(unrelatedUrl).cleanedUrl)
    }

    @Test
    fun `amazon readable product name urls preserve existing slugs parse html titles and reject bot pages`() {
        // 1. Existing product slug preserved & /ref= stripped when includeAmazonProductName = true
        val desktopAmazon = "https://www.amazon.com/Apple-AirPods-Wireless-Earbuds-Charging/dp/B08N5WRWNW/ref=sr_1_1?lv=shuf&social_share=cm_sw_r_apan_dp_123&smid=ATVPDKIKX0DER"
        val withName = LinkCleaner.cleanText(desktopAmazon, includeAmazonProductName = true)
        assertEquals(
            "https://www.amazon.com/Apple-AirPods-Wireless-Earbuds-Charging/dp/B08N5WRWNW?smid=ATVPDKIKX0DER",
            withName.cleanedUrl
        )
        assertFalse(LinkCleaner.isBareAmazonProductUrl(withName.cleanedUrl))

        // 2. Compact /dp/<ASIN> restored when includeAmazonProductName = false
        val compact = LinkCleaner.cleanText(desktopAmazon, includeAmazonProductName = false)
        assertEquals("https://www.amazon.com/dp/B08N5WRWNW?smid=ATVPDKIKX0DER", compact.cleanedUrl)
        assertTrue(LinkCleaner.isBareAmazonProductUrl(compact.cleanedUrl))

        // 3. applyAmazonProductSlug inserts clean slug while preserving allowed query params
        val enriched = LinkCleaner.applyAmazonProductSlug(
            "https://www.amazon.com/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER",
            "Sony WH-1000XM5 Wireless Industry Leading Noise Canceling Headphones"
        )
        assertEquals(
            "https://www.amazon.com/Sony-WH-1000XM5-Wireless-Industry-Leading-Noise-Canceling-Headphones/dp/B0B9NNWXVP?smid=ATVPDKIKX0DER",
            enriched
        )

        // 4. HTML parser Priority 1: Amazon's own <link rel="canonical"> slug
        val canonicalHtml = """
            <html><head>
              <link rel="canonical" href="https://www.amazon.com/Anker-Nano-Charger-Compact-Foldable/dp/B0B9NNWXVP" />
              <title>Amazon.com: Anker Nano Charger : Electronics</title>
            </head><body></body></html>
        """.trimIndent()
        assertEquals(
            "Anker-Nano-Charger-Compact-Foldable",
            com.example.cleaner.UrlExpander.extractAmazonProductSlugFromHtml(canonicalHtml, "B0B9NNWXVP")
        )

        // 5. HTML parser Priority 2: #productTitle and <title> fallback with site/department stripping
        val titleHtml = """
            <html><head>
              <title>Amazon.com: Breville Barista Express Espresso Machine, Brushed Stainless Steel : Home &amp; Kitchen</title>
            </head><body></body></html>
        """.trimIndent()
        val slugFromTitle = com.example.cleaner.UrlExpander.extractAmazonProductSlugFromHtml(titleHtml, "B0B9NNWXVP")
        assertNotNull(slugFromTitle)
        assertTrue(slugFromTitle!!.startsWith("Breville-Barista-Express-Espresso-Machine"))
        assertTrue("Slug should be capped cleanly <= 70 chars: $slugFromTitle", slugFromTitle.length <= 70)
        assertFalse(slugFromTitle.contains("Amazon", ignoreCase = true))
        assertFalse(slugFromTitle.contains("Kitchen", ignoreCase = true))

        // 6. Bot-challenge / CAPTCHA HTML must be rejected cleanly
        val captchaHtml = """
            <html><head><title>Robot Check</title></head>
            <body><p>Enter the characters you see below</p>
            <p>Sorry, we just need to make sure you're not a robot. api-services-support@amazon.com</p></body></html>
        """.trimIndent()
        assertNull(com.example.cleaner.UrlExpander.extractAmazonProductSlugFromHtml(captchaHtml, "B0B9NNWXVP"))

        // 7. PreferencesManager defaults includeAmazonProductName to true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = com.example.data.PreferencesManager(context)
        assertTrue(prefs.includeAmazonProductName.value)
    }

    @Test
    fun `generated build_time asset is bundled with UTC timestamp format`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val buildTime = context.assets.open("build_time.txt").bufferedReader().use { it.readText().trim() }
        val expectedPattern = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2} UTC$""")
        assertTrue("Unexpected build_time.txt format: $buildTime", expectedPattern.matches(buildTime))
    }

    @Test
    fun `bluesky v33 structured query planner avoids wildcards and handles bloomberg url domain date and shortener tiers`() {
        val target = "https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security?sref=TRACK123"
        val profile = com.example.cleaner.GiftPublisherRegistry.findProfileForUrl(target)
        assertNotNull(profile)

        val canonical = com.example.cleaner.GiftPublisherRegistry.extractCanonicalUrl(target)
        assertEquals(
            "https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security",
            canonical
        )
        assertEquals("2026-12-21", com.example.cleaner.GiftPublisherRegistry.extractUrlDateHint(target))

        val queries = com.example.cleaner.GiftLinkDiscoveryEngine.buildBlueskySearchQueries(
            targetUrl = target,
            profile = profile!!,
            detectedTitle = "Private Equity's Zombie Crisis Is Coming for Cyber Security"
        )
        assertTrue("Expected at least 4 tiered Bluesky queries", queries.size >= 4)
        assertTrue("Must never emit invalid q=* wildcard", queries.none { it.q.trim() == "*" })

        // Tier 1: canonical URL lookup
        assertEquals("url", queries[0].stageLabel)
        assertEquals(canonical, queries[0].q)

        // Tier 2: structured domain= + compact high-signal keywords without rigid "gift"
        val domainKeywords = queries.first { it.stageLabel == "domain_keywords" }
        assertEquals("bloomberg.com", domainKeywords.domain)
        assertFalse("Tier 2 should not require literal 'gift' word", domainKeywords.q.contains("gift"))
        assertTrue(domainKeywords.q.contains("private"))
        assertTrue(domainKeywords.q.contains("equity"))
        assertTrue(domainKeywords.q.contains("zombie"))

        // Tier 3: structured domain= + gift sweep
        val domainGift = queries.first { it.stageLabel == "domain_gift" }
        assertEquals("bloomberg.com", domainGift.domain)
        assertEquals("gift", domainGift.q)

        // Tier 4: inline domain: recent sweep with day-1 timezone-safe since= hint & limit=100
        val domainRecent = queries.first { it.stageLabel == "domain_recent" }
        assertEquals("domain:bloomberg.com", domainRecent.q)
        assertEquals("2026-12-20", domainRecent.since)
        assertEquals(100, domainRecent.limit)
        val endpoint = com.example.cleaner.GiftLinkDiscoveryEngine.buildBlueskySearchEndpoint("https://bsky.social", domainRecent)
        assertTrue(endpoint.contains("limit=100"))
        assertTrue(endpoint.contains("since=2026-12-20"))

        // Tier 5: official shortener fallback (bloom.bg)
        val shortenerTier = queries.firstOrNull { it.stageLabel == "shortener_domain" }
        assertNotNull(shortenerTier)
        assertEquals("bloom.bg", shortenerTier!!.domain)

        // Bluesky Web handoff link uses structured domain: operator
        val handoffs = com.example.cleaner.GiftPublisherRegistry.buildWebSearchHandoffLinks(target, profile, null)
        val bskyHandoff = handoffs.first { it.engineName == "Bluesky" }
        assertTrue(
            "Bluesky web handoff should use domain:bloomberg.com, got: ${bskyHandoff.url}",
            bskyHandoff.url.contains("domain%3Abloomberg.com")
        )
    }

    @Test
    fun `bluesky v33 extracts bloomberg accessToken gift links from thread replies recordWithMedia quoted facets and prioritizes shorteners`() {
        val target = "https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security"
        val profile = com.example.cleaner.GiftPublisherRegistry.findProfileForUrl(target)!!

        // 1. Thread JSON where main post links paywalled card & self-reply holds the Bloomberg accessToken gift link
        val threadJson = """
            {
              "thread": {
                "post": {
                  "uri": "at://did:plc:ballou/app.bsky.feed.post/3n56owi2guc24",
                  "replyCount": 2,
                  "author": { "handle": "brendanballou.bsky.social" },
                  "record": {
                    "text": "Private equity firms buying cybersecurity vendors is a looming disaster.",
                    "createdAt": "2026-12-21T14:00:00.000Z"
                  },
                  "embed": {
                    "external": {
                      "uri": "https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security",
                      "title": "Private Equity's Zombie Crisis Is Coming for Cyber Security"
                    }
                  }
                },
                "replies": [
                  {
                    "post": {
                      "uri": "at://did:plc:ballou/app.bsky.feed.post/3n56owreply01",
                      "replyCount": 0,
                      "author": { "handle": "brendanballou.bsky.social" },
                      "record": {
                        "text": "Here is a free read:",
                        "createdAt": "2026-12-21T14:01:00.000Z",
                        "reply": { "parent": { "uri": "at://did:plc:ballou/app.bsky.feed.post/3n56owi2guc24" } }
                      },
                      "embed": {
                        "external": {
                          "uri": "https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security?accessToken=eyJhbGciOiJIUzI1NiJ9.GIFT12345&sref=TRACK999&embedded-checkout=true"
                        }
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val threadMentions = com.example.cleaner.GiftLinkDiscoveryEngine.parseBlueskyThreadJson(threadJson)
        assertEquals(2, threadMentions.size)

        // Main post should be selected for thread inspection before replies were fetched
        val selectedThreads = com.example.cleaner.GiftLinkDiscoveryEngine.selectBlueskyThreadsToInspect(
            mentions = listOf(threadMentions.first()),
            targetUrl = target,
            profile = profile,
            detectedTitle = null
        )
        assertEquals(listOf("at://did:plc:ballou/app.bsky.feed.post/3n56owi2guc24"), selectedThreads)

        // Reply's Bloomberg accessToken URL must match target article & survive LinkCleaner while stripping sref/embedded-checkout
        val replyGiftUrl = threadMentions[1].candidateUrls.first()
        assertEquals("accessToken", com.example.cleaner.GiftPublisherRegistry.detectGiftSignature(replyGiftUrl, profile))
        assertTrue(com.example.cleaner.GiftPublisherRegistry.matchesTargetArticle(replyGiftUrl, target, profile))
        val cleanedGift = LinkCleaner.cleanSingleUrl(replyGiftUrl, strictMode = true).cleanedUrl
        assertTrue("accessToken must survive strict cleaning", cleanedGift.contains("accessToken=eyJhbGciOiJIUzI1NiJ9.GIFT12345"))
        assertFalse("sref tracker must be stripped", cleanedGift.contains("sref="))
        assertFalse("embedded-checkout tracker must be stripped", cleanedGift.contains("embedded-checkout="))

        // 2. Quoted post inside recordWithMedia#view (`embed.record.record.value.facets`) must be extracted
        val quotedFacetJson = """
            {
              "posts": [
                {
                  "uri": "at://did:plc:quoter/app.bsky.feed.post/3n56quote99",
                  "author": { "handle": "reader.bsky.social" },
                  "record": { "text": "Boosting this!", "createdAt": "2026-12-21T15:00:00.000Z" },
                  "embed": {
                    "record": {
                      "record": {
                        "value": {
                          "text": "Unlocked link inside quoted facet",
                          "facets": [
                            {
                              "features": [
                                { "uri": "https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security?accessToken=QUOTED_TOKEN_777" }
                              ]
                            }
                          ]
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val quotedMentions = com.example.cleaner.GiftLinkDiscoveryEngine.parseBlueskyPostsJson(quotedFacetJson)
        assertEquals(1, quotedMentions.size)
        assertTrue(quotedMentions.first().candidateUrls.any { it.contains("accessToken=QUOTED_TOKEN_777") })

        // 3. Relevance prioritization puts article-related bloom.bg shortlink ahead of unrelated shortlinks
        val unrelatedShortener = com.example.cleaner.GiftLinkDiscoveryEngine.RawSocialMention(
            candidateUrls = listOf("https://bloom.bg/unrelated1"),
            platform = com.example.model.GiftSourcePlatform.BLUESKY,
            authorLabel = "@other",
            sourcePostUrl = "https://bsky.app/profile/other/post/1",
            postSnippet = "Morning bond market open"
        )
        val relevantShortener = com.example.cleaner.GiftLinkDiscoveryEngine.RawSocialMention(
            candidateUrls = listOf("https://bloom.bg/cyberGift1"),
            platform = com.example.model.GiftSourcePlatform.BLUESKY,
            authorLabel = "@brendanballou.bsky.social",
            sourcePostUrl = "https://bsky.app/profile/brendanballou.bsky.social/post/3n56owi2guc24",
            postSnippet = "Gift link for the private equity zombie cybersecurity story"
        )
        val prioritized = com.example.cleaner.GiftLinkDiscoveryEngine.prioritizeMentionsForMatching(
            mentions = listOf(unrelatedShortener, relevantShortener),
            targetUrl = target,
            profile = profile,
            detectedTitle = null
        )
        assertEquals("https://bloom.bg/cyberGift1", prioritized.first().candidateUrls.first())
    }

    @Test
    fun `reddit v34 isolated multi-profile allowlists me parser and reddit web handoff enforce strict isolation`() {
        // 1. Top-level interactive login URL allowlist strictly requires HTTPS official Reddit domains
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("https://www.reddit.com/login"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("https://old.reddit.com/"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("https://accounts.reddit.com/login"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("http://www.reddit.com/login"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("https://evil-reddit.com/login"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("file:///android_asset/steal.html"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl("javascript:alert(1)"))

        // 2. Headless JSON allowlist permits only /api/me.json, /search.json, and thread .json endpoints (no /robots.txt)
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://www.reddit.com/robots.txt"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://old.reddit.com/api/me.json"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://www.reddit.com/api/me.json"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://old.reddit.com/search.json?q=nytimes&sort=new"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://www.reddit.com/r/technology/comments/abc123/story_title.json?limit=25&raw_json=1"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://www.reddit.com/r/technology/"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("https://evil.example.com/search.json"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessJsonUrl("http://www.reddit.com/search.json"))

        // 3. Post-login redirect detection distinguishes login/register pages from authenticated home/subreddits
        assertFalse(com.example.data.RedditIsolatedProfileManager.isLikelyPostLoginRedditUrl("https://www.reddit.com/login"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isLikelyPostLoginRedditUrl("https://www.reddit.com/register/"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isLikelyPostLoginRedditUrl("https://www.reddit.com/"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isLikelyPostLoginRedditUrl("https://www.reddit.com/r/androiddev/"))

        // 4. /api/me.json parser extracts authenticated username and returns null for anonymous visitors
        assertEquals(
            "marc_test",
            com.example.data.RedditIsolatedProfileManager.parseRedditMeUsername("""{"kind":"t2","data":{"name":"marc_test","id":"abc123"}}""")
        )
        assertNull(com.example.data.RedditIsolatedProfileManager.parseRedditMeUsername("""{"kind":"t2","data":{}}"""))
        assertNull(com.example.data.RedditIsolatedProfileManager.parseRedditMeUsername("""{}"""))

        // 5. Reddit Web handoff link is included in zero-key browser fallbacks with sort=new
        val nytUrl = "https://www.nytimes.com/2026/12/21/technology/ai-grid-story.html"
        val nytProfile = com.example.cleaner.GiftPublisherRegistry.findProfileForUrl(nytUrl)!!
        val handoffs = com.example.cleaner.GiftPublisherRegistry.buildWebSearchHandoffLinks(nytUrl, nytProfile, null)
        val redditHandoff = handoffs.firstOrNull { it.engineName == "Reddit" }
        assertNotNull("Expected Reddit Web handoff link", redditHandoff)
        assertEquals("Reddit Web", redditHandoff!!.label)
        assertTrue(redditHandoff.url.startsWith("https://www.reddit.com/search/?q="))
        assertTrue(redditHandoff.url.contains("nytimes.com"))
        assertTrue(redditHandoff.url.contains("sort=new"))
    }

    @Test
    fun `reddit v34 gift discovery skips anonymous 403s uses isolated profile session and handles expiry`() = kotlinx.coroutines.runBlocking {
        val target = "https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html"
        val profile = com.example.cleaner.GiftPublisherRegistry.findProfileForUrl(target)!!

        // 1. Signed-out isolated profile skips anonymous HTTP 403 request completely
        var signedOutCalls = 0
        val signedOutClient = object : com.example.data.RedditAuthenticatedClient {
            override val isMultiProfileSupported = true
            override val isSignedIn = false
            override val signedInUsername: String? = null
            override suspend fun <T> withAuthenticatedSession(
                block: suspend (com.example.data.RedditAuthenticatedSession) -> T
            ): T {
                signedOutCalls++
                error("Should not open headless WebView when signed out")
            }
            override fun markSessionExpired(reason: String) {}
        }
        val (signedOutReport, signedOutCandidates) = com.example.cleaner.GiftLinkDiscoveryEngine.searchReddit(
            targetUrl = target,
            profile = profile,
            detectedTitle = "AI Chips Energy",
            redditClient = signedOutClient
        )
        assertEquals(0, signedOutCalls)
        assertEquals(com.example.model.GiftSourceScanStatus.AUTH_REQUIRED, signedOutReport.status)
        assertEquals("SIGN IN · PROFILE", signedOutReport.shortStatusLabel)
        assertFalse(signedOutReport.usedAuthenticatedSession)
        assertTrue(signedOutCandidates.isEmpty())

        // 2. Authenticated isolated profile fetches search.json + thread comments and extracts cleaned gift link
        val mockSearchJson = """
            {
              "data": {
                "children": [
                  {
                    "data": {
                      "subreddit": "technology",
                      "permalink": "/r/technology/comments/xyz789/ai_chips_energy/",
                      "url": "https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html",
                      "title": "AI Chips Energy Discussion"
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val mockCommentsJson = """
            [
              { "data": { "children": [] } },
              {
                "data": {
                  "children": [
                    {
                      "kind": "t1",
                      "data": {
                        "subreddit": "technology",
                        "permalink": "/r/technology/comments/xyz789/ai_chips_energy/c1/",
                        "body": "Gift link: https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html?unlocked_article_code=1.REDDIT_ISO.999&smid=nytcore-android-share"
                      }
                    }
                  ]
                }
              }
            ]
        """.trimIndent()
        val fetchedUrls = mutableListOf<String>()
        val authClient = object : com.example.data.RedditAuthenticatedClient {
            override val isMultiProfileSupported = true
            override val isSignedIn = true
            override val signedInUsername = "marc_iso"
            override suspend fun <T> withAuthenticatedSession(
                block: suspend (com.example.data.RedditAuthenticatedSession) -> T
            ): T {
                return block(object : com.example.data.RedditAuthenticatedSession {
                    override suspend fun fetchJson(url: String, maxBytes: Long): com.example.data.RedditProfileFetchResult {
                        fetchedUrls.add(url)
                        return if (url.contains("/search.json")) {
                            com.example.data.RedditProfileFetchResult(200, mockSearchJson, "application/json", 42L)
                        } else {
                            com.example.data.RedditProfileFetchResult(200, mockCommentsJson, "application/json", 38L)
                        }
                    }

                    override suspend fun loadPageHtml(url: String, maxBytes: Long): com.example.data.RedditProfileFetchResult {
                        error("HTML fallback should not run when JSON succeeded")
                    }
                })
            }
            override fun markSessionExpired(reason: String) {}
        }
        val (authReport, authCandidates) = com.example.cleaner.GiftLinkDiscoveryEngine.searchReddit(
            targetUrl = target,
            profile = profile,
            detectedTitle = "AI Chips Energy",
            redditClient = authClient
        )
        assertEquals(2, fetchedUrls.size)
        assertEquals(com.example.model.GiftSourceScanStatus.FOUND, authReport.status)
        assertTrue(authReport.usedAuthenticatedSession)
        assertEquals(1, authReport.inspectedThreadsCount)
        assertEquals(1, authCandidates.size)
        assertEquals(
            "https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html?unlocked_article_code=1.REDDIT_ISO.999",
            authCandidates.first().giftUrl
        )

        // 3. When .json returns 403, automatically falls back to old.reddit.com HTML search + thread HTML without expiring session
        var fallbackExpiredCalled = false
        val mockSearchHtml = """
            <div class="search-result search-result-link">
              <a class="search-title" href="https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html">AI Chips Energy</a>
              <a class="search-comments" href="https://old.reddit.com/r/technology/comments/html456/ai_chips_energy/">42 comments</a>
            </div>
        """.trimIndent()
        val mockThreadHtml = """
            <div class="comment">
              <div class="usertext-body">
                <p>Here is a gift link: <a href="https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html?unlocked_article_code=1.HTML_FALLBACK.777&amp;smid=nytcore-android-share">NYT Gift</a></p>
              </div>
            </div>
        """.trimIndent()
        val htmlFallbackClient = object : com.example.data.RedditAuthenticatedClient {
            override val isMultiProfileSupported = true
            override val isSignedIn = true
            override val signedInUsername = "marc_iso"
            override suspend fun <T> withAuthenticatedSession(
                block: suspend (com.example.data.RedditAuthenticatedSession) -> T
            ): T {
                return block(object : com.example.data.RedditAuthenticatedSession {
                    override suspend fun fetchJson(url: String, maxBytes: Long): com.example.data.RedditProfileFetchResult {
                        return com.example.data.RedditProfileFetchResult(403, "Blocked", "text/html", 20L)
                    }

                    override suspend fun loadPageHtml(url: String, maxBytes: Long): com.example.data.RedditProfileFetchResult {
                        return if (url.contains("/search?")) {
                            com.example.data.RedditProfileFetchResult(200, mockSearchHtml, "text/html", 65L)
                        } else {
                            com.example.data.RedditProfileFetchResult(200, mockThreadHtml, "text/html", 58L)
                        }
                    }
                })
            }
            override fun markSessionExpired(reason: String) {
                fallbackExpiredCalled = true
            }
        }
        val (fallbackReport, fallbackCandidates) = com.example.cleaner.GiftLinkDiscoveryEngine.searchReddit(
            targetUrl = target,
            profile = profile,
            detectedTitle = "AI Chips Energy",
            redditClient = htmlFallbackClient
        )
        assertFalse("Session must NOT be expired when HTML fallback succeeds", fallbackExpiredCalled)
        assertEquals(com.example.model.GiftSourceScanStatus.FOUND, fallbackReport.status)
        assertTrue(fallbackReport.detail.contains("(HTML)"))
        assertEquals(1, fallbackReport.inspectedThreadsCount)
        assertEquals(1, fallbackCandidates.size)
        assertEquals(
            "https://www.nytimes.com/2026/12/21/technology/ai-chips-energy.html?unlocked_article_code=1.HTML_FALLBACK.777",
            fallbackCandidates.first().giftUrl
        )

        // 4. Truly expired session (HTTP 403 on BOTH JSON and HTML) invokes markSessionExpired and returns AUTH_REQUIRED
        var expiredNotice: String? = null
        val expiredClient = object : com.example.data.RedditAuthenticatedClient {
            override val isMultiProfileSupported = true
            override val isSignedIn = true
            override val signedInUsername = "marc_iso"
            override suspend fun <T> withAuthenticatedSession(
                block: suspend (com.example.data.RedditAuthenticatedSession) -> T
            ): T {
                return block(object : com.example.data.RedditAuthenticatedSession {
                    override suspend fun fetchJson(url: String, maxBytes: Long) =
                        com.example.data.RedditProfileFetchResult(403, "Blocked", "text/html", 25L)

                    override suspend fun loadPageHtml(url: String, maxBytes: Long) =
                        com.example.data.RedditProfileFetchResult(403, "Blocked", "text/html", 25L)
                })
            }
            override fun markSessionExpired(reason: String) {
                expiredNotice = reason
            }
        }
        val (expiredReport, _) = com.example.cleaner.GiftLinkDiscoveryEngine.searchReddit(
            targetUrl = target,
            profile = profile,
            detectedTitle = "AI Chips Energy",
            redditClient = expiredClient
        )
        assertNotNull(expiredNotice)
        assertEquals(com.example.model.GiftSourceScanStatus.AUTH_REQUIRED, expiredReport.status)
        assertEquals("HTTP 403 · RE-LOGIN", expiredReport.shortStatusLabel)
        assertTrue(expiredReport.usedAuthenticatedSession)
    }

    @Test
    fun `reddit v35 sanitizes chrome user agent and extracts logged-in username from reddit html`() {
        val wvUa = "Mozilla/5.0 (Linux; Android 15; Pixel Tablet Build/AP3A.241105.007; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Safari/537.36"
        val cleanUa = com.example.data.RedditIsolatedProfileManager.sanitizeChromeUserAgent(wvUa)
        assertFalse(cleanUa.contains("; wv"))
        assertFalse(cleanUa.contains("Version/4.0"))
        assertTrue(cleanUa.contains("Chrome/131.0.6778.200"))
        assertTrue(cleanUa.contains("Pixel Tablet"))

        val oldHtmlLoggedIn = """<script>r.setup({"logged": "marc_slemko", "cur_site": "t3"})</script>"""
        assertEquals("marc_slemko", com.example.data.RedditIsolatedProfileManager.extractUsernameFromRedditHtml(oldHtmlLoggedIn))

        val oldHtmlSpanUser = """<span class="user"><a href="https://old.reddit.com/user/znep_reader/">znep_reader</a></span>"""
        assertEquals("znep_reader", com.example.data.RedditIsolatedProfileManager.extractUsernameFromRedditHtml(oldHtmlSpanUser))

        val oldHtmlLoggedOut = """<script>r.setup({"logged": false})</script><a href="https://old.reddit.com/login">log in</a>"""
        assertNull(com.example.data.RedditIsolatedProfileManager.extractUsernameFromRedditHtml(oldHtmlLoggedOut))

        val shredditLoggedIn = """<shreddit-app user-logged-in="true" data-user-name="tablet_tester"></shreddit-app>"""
        assertEquals("tablet_tester", com.example.data.RedditIsolatedProfileManager.extractUsernameFromRedditHtml(shredditLoggedIn))

        assertTrue(com.example.data.RedditIsolatedProfileManager.hasRedditAuthCookieNames("loid=abc; reddit_session=xyz; edgebucket=1"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.hasRedditAuthCookieNames("loid=abc; edgebucket=1; csv=2"))

        // Headless allowlist permits old.reddit.com HTML & JSON while rejecting static assets, traversal, and non-Reddit hosts
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessUrl("https://old.reddit.com/"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessUrl("https://old.reddit.com/search?q=nytimes&sort=new"))
        assertTrue(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessUrl("https://old.reddit.com/r/technology/comments/abc123/ai_chips/?sort=top"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessUrl("https://old.reddit.com/r/technology/comments/../../api/v1/x.json"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessUrl("https://www.redditstatic.com/app.js"))
        assertFalse(com.example.data.RedditIsolatedProfileManager.isAllowedRedditHeadlessUrl("https://evil.example/search.json"))
    }

    @Test
    fun `wsj v37 detects 6-char st gift tokens matches techmeme bluesky facet and builds article-id and clean possessive queries`() {
        val target = "https://www.wsj.com/tech/ai/googles-ai-powered-answers-are-squeezing-its-cash-cow-ad-business-45cd1bc1"
        val techmemeGiftUrl = "$target?st=wFYd59&reflink=desktopwebshare_permalink"
        val profile = com.example.cleaner.GiftPublisherRegistry.findProfileForUrl(target)
        assertNotNull(profile)

        // 1. Modern 6-character Base62 WSJ `st=` gift tokens (e.g. `wFYd59`) must be recognized & preserved
        assertEquals("st", com.example.cleaner.GiftPublisherRegistry.detectGiftSignature(techmemeGiftUrl, profile!!))
        assertTrue(com.example.cleaner.GiftPublisherRegistry.matchesTargetArticle(techmemeGiftUrl, target, profile))

        // Generic short flags / English words on `st=` must still be rejected
        assertNull(com.example.cleaner.GiftPublisherRegistry.detectGiftSignature("$target?st=1", profile))
        assertNull(com.example.cleaner.GiftPublisherRegistry.detectGiftSignature("$target?st=web", profile))
        assertNull(com.example.cleaner.GiftPublisherRegistry.detectGiftSignature("$target?st=true", profile))
        assertNull(com.example.cleaner.GiftPublisherRegistry.detectGiftSignature("$target?st=share", profile))

        // Offline access assessment recognizes `?st=wFYd59` as already carrying a valid WSJ gift token
        val offlineAssessment = com.example.cleaner.AccessRestrictionDetector.assessOffline(techmemeGiftUrl)
        assertTrue("WSJ st=wFYd59 must be recognized offline as already gifted", offlineAssessment.alreadyHasGiftToken)
        assertEquals("st", offlineAssessment.detectedGiftParam)

        // 2. End-to-end Bluesky Techmeme post JSON (`Main Link` facet) matches & strips `reflink` while keeping `st=wFYd59`
        val techmemePostJson = """
            {
              "posts": [
                {
                  "uri": "at://did:plc:techmeme/app.bsky.feed.post/3n5avqmsgkb2s",
                  "replyCount": 0,
                  "author": { "handle": "techmeme.com" },
                  "record": {
                    "text": "Sources: Google is testing changes to its AI ads to improve AI Overviews and AI Mode click-throughs, including experimenting with ad placement within an answer (Wall Street Journal)\n\nMain Link | Techmeme Permalink",
                    "createdAt": "2026-12-22T11:30:00.000Z",
                    "facets": [
                      {
                        "features": [
                          {
                            "${'$'}type": "app.bsky.richtext.facet#link",
                            "uri": "https://www.wsj.com/tech/ai/googles-ai-powered-answers-are-squeezing-its-cash-cow-ad-business-45cd1bc1?st=wFYd59&reflink=desktopwebshare_permalink"
                          }
                        ]
                      },
                      {
                        "features": [
                          {
                            "${'$'}type": "app.bsky.richtext.facet#link",
                            "uri": "https://www.techmeme.com/261222/p12#a261222p12"
                          }
                        ]
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsedMentions = com.example.cleaner.GiftLinkDiscoveryEngine.parseBlueskyPostsJson(techmemePostJson)
        assertEquals(1, parsedMentions.size)
        assertEquals("@techmeme.com", parsedMentions.first().authorLabel)
        assertEquals("https://bsky.app/profile/techmeme.com/post/3n5avqmsgkb2s", parsedMentions.first().sourcePostUrl)

        val matchedCandidates = com.example.cleaner.GiftLinkDiscoveryEngine.matchMentionsToGiftCandidates(
            mentions = parsedMentions,
            targetUrl = target,
            profile = profile,
            traces = mutableListOf(),
            traceCategory = "GIFT:BLUESKY"
        )
        assertEquals(1, matchedCandidates.size)
        assertEquals("$target?st=wFYd59", matchedCandidates.first().giftUrl)
        assertEquals("st", matchedCandidates.first().giftParamMatched)
        assertEquals("@techmeme.com", matchedCandidates.first().authorLabel)

        // 3. Bluesky query builder includes unique WSJ article ID (`45cd1bc1`) and clean possessive keywords (`google` not `googles`)
        assertEquals("45cd1bc1", com.example.cleaner.GiftPublisherRegistry.extractUniqueArticleIdForUrl(target))
        val queriesWithTitle = com.example.cleaner.GiftLinkDiscoveryEngine.buildBlueskySearchQueries(
            targetUrl = target,
            profile = profile,
            detectedTitle = "Google's AI-Powered Answers Are Squeezing Its Cash-Cow Ad Business"
        )
        val articleIdQuery = queriesWithTitle.firstOrNull { it.stageLabel == "domain_article_id" }
        assertNotNull("Expected unique article-ID Bluesky search tier", articleIdQuery)
        assertEquals("45cd1bc1", articleIdQuery!!.q)
        assertEquals("wsj.com", articleIdQuery.domain)

        val keywordQuery = queriesWithTitle.first { it.stageLabel == "domain_keywords" }
        assertTrue("Expected clean 'google' token from title, got: ${keywordQuery.q}", keywordQuery.q.split(' ').contains("google"))
        assertFalse("Should avoid squashed possessive 'googles' when title is known", keywordQuery.q.split(' ').contains("googles"))
    }
}
