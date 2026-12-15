package com.example.cleaner

import android.content.Context
import android.net.Uri
import com.example.model.CleanResult
import com.example.model.ExpansionWarningType
import com.example.model.RedirectHop
import com.example.model.StrippedParam

object LinkCleaner {

    private val URL_REGEX = Regex(
        """((?:https?|fb)://[^\s<>"'\)]+)""",
        RegexOption.IGNORE_CASE
    )

    private val AMAZON_PRODUCT_PATH_REGEX = Regex(
        """^(.*?)(?:/dp/|/gp/product/|/gp/aw/d/)([A-Z0-9]{10})(?:/.*|$)""",
        RegexOption.IGNORE_CASE
    )

    private val AMAZON_APEX_DOMAINS = setOf(
        "amazon.com", "amazon.co.uk", "amazon.de", "amazon.fr", "amazon.ca",
        "amazon.es", "amazon.it", "amazon.in", "amazon.co.jp", "amazon.com.au",
        "amazon.com.mx", "amazon.com.br", "amazon.nl", "amazon.se", "amazon.pl",
        "amazon.sg", "amazon.ae", "amazon.sa", "amazon.com.be", "amazon.com.tr",
        "amazon.eg"
    )

    /**
     * Seller-offer query parameters preserved on Amazon product detail pages (/dp/<ASIN>,
     * /gp/product/<ASIN>, /gp/aw/d/<ASIN>) even under product-page allowlist sanitization.
     */
    private val AMAZON_PRODUCT_ALLOWED_PARAMS = setOf(
        "smid",
        "m",
        "aod"
    )

    private val AMAZON_SLUG_IGNORED_SEGMENTS = setOf(
        "-", "dp", "gp", "product", "aw", "d", "en", "es", "fr", "de", "it", "ja", "pt"
    )

    private val AMAZON_SLUG_REJECTED_NORMALIZED = setOf(
        "dp", "gp", "product", "amazon", "amazon-com", "robot-check",
        "sorry-something-went-wrong", "page-not-found", "amazon-sign-in", "sign-in"
    )

    private val INSTAGRAM_MEDIA_PATH_REGEX = Regex(
        """^/(?:[A-Za-z0-9._-]+/)?(?:reel|reels|p|tv)/[A-Za-z0-9_-]+/?$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Short or generic parameter names that are cataloged in [KNOWN_TRACKING_PARAMS] for
     * forensic badge attribution and the Rule Dictionary, but are only stripped when matched
     * on their respective platform hosts.
     */
    private val HOST_SCOPED_ONLY_PARAMS = setOf(
        "ved",
        "ei",
        "uact",
        "pt",
        "pi",
        "timestamp",
        "user_id",
        "rsd",
        "edk",
        "lv",
        "channelid",
        "plpredirect"
    )

    val KNOWN_TRACKING_PARAMS = mapOf(
        // Google / Marketing & Search
        "utm_source" to ("Google / Marketing" to "Identifies advertiser or site sending traffic"),
        "utm_medium" to ("Google / Marketing" to "Identifies marketing medium (e.g. cpc, email, banner)"),
        "utm_campaign" to ("Google / Marketing" to "Identifies specific product campaign"),
        "utm_term" to ("Google / Marketing" to "Identifies paid search keywords"),
        "utm_content" to ("Google / Marketing" to "Used for A/B testing ad variations"),
        "utm_id" to ("Google / Marketing" to "Campaign identification number"),
        "utm_reader" to ("Google / Marketing" to "RSS/reader application tag"),
        "utm_place" to ("Google / Marketing" to "Placement location tag"),
        "utm_name" to ("Google / Marketing" to "Campaign label"),
        "gclid" to ("Google Ads" to "Google Click Identifier used to track ad conversion"),
        "gclsrc" to ("Google Ads" to "Google Click Source identifier"),
        "dclid" to ("Google Display" to "DoubleClick Click Identifier"),
        "gad_source" to ("Google Ads" to "Google Ads delivery origin indicator"),
        "gbraid" to ("Google Ads" to "Google Web-to-App measurement identifier"),
        "wbraid" to ("Google Ads" to "Google App-to-Web measurement identifier"),
        "_ga" to ("Google Analytics" to "Google Analytics client persistent ID"),
        "_gl" to ("Google Analytics" to "Cross-domain linking identifier"),
        "gs_l" to ("Google Search" to "Google search telemetry token"),
        "ved" to ("Google Search" to "Google Search result click and share tracking token"),
        "ei" to ("Google Search" to "Google Search session event identifier"),
        "sxsrf" to ("Google Search" to "Google Search cross-request state and session tracking token"),
        "sca_esv" to ("Google Search" to "Google Search client experiment version tracking token"),
        "uact" to ("Google Search" to "Google Search user action telemetry parameter"),
        "gws_rd" to ("Google Search" to "Google Web Server country redirect tracking parameter"),

        // Meta (Facebook, Instagram & Threads)
        "fbclid" to ("Meta / Facebook" to "Facebook Click Identifier for user profiling"),
        "mibextid" to ("Meta / Facebook" to "Mobile in-app browser external share tracker"),
        "rdid" to ("Meta / Facebook" to "Referral device telemetry token"),
        "rc" to ("Meta / Facebook" to "Referral content tracking token"),
        "share_url" to ("Meta / Facebook" to "Share telemetry parameter"),
        "__tn__" to ("Meta / Facebook" to "Timeline navigation tracking token"),
        "__cft__" to ("Meta / Facebook" to "Feed interaction tracking token"),
        "fb_action_ids" to ("Meta / Facebook" to "Facebook Graph API action tracking"),
        "fb_action_types" to ("Meta / Facebook" to "Facebook user activity category"),
        "fb_source" to ("Meta / Facebook" to "Origin link tracking"),
        "fb_ref" to ("Meta / Facebook" to "Referral source token"),
        "hpt_id" to ("Meta / Facebook" to "Home page timeline tracking"),
        "fref" to ("Meta / Facebook" to "Feed referral tracking"),
        "hc_location" to ("Meta / Facebook" to "Home container location token"),
        "notif_id" to ("Meta / Facebook" to "Notification telemetry reference ID"),
        "notif_t" to ("Meta / Facebook" to "Notification type tag"),
        "wtsid" to ("Meta / Facebook" to "Facebook web-to-share session tracking identifier"),
        "_rdc" to ("Meta / Facebook" to "Facebook mobile redirect datacenter telemetry"),
        "_rdr" to ("Meta / Facebook" to "Facebook redirect routing flag"),
        "igshid" to ("Instagram" to "Instagram unique user share identifier"),
        "igsh" to ("Instagram" to "Instagram short share telemetry token"),
        "knvt" to ("Instagram / Meta" to "Instagram Reel and post share telemetry token"),
        "exln" to ("Instagram / Meta" to "Instagram external link share and user session tracking token"),
        "obrf" to ("Instagram / Meta" to "Instagram off-platform browse referral tag"),
        "vrfl" to ("Instagram / Meta" to "Instagram verification referral link token"),
        "srtk" to ("Instagram / Meta" to "Instagram share routing token"),
        "cplk" to ("Instagram / Meta" to "Instagram copy link session tracker"),
        "dlrf" to ("Instagram / Meta" to "Instagram direct link referral tracker"),
        "mdxt" to ("Instagram / Meta" to "Instagram media external tracking token"),
        "ig_rid" to ("Instagram / Meta" to "Instagram request and recommendation tracking identifier"),
        "ig_mid" to ("Instagram / Meta" to "Instagram machine/device session identifier"),
        "ig_web_copy_link" to ("Instagram / Meta" to "Instagram web copy-link share tracking parameter"),
        "ig_web_button_share_sheet" to ("Instagram / Meta" to "Instagram web share-sheet attribution flag"),
        "funlid" to ("Instagram / Meta" to "Instagram funnel session tracking identifier"),
        "source_surface" to ("Instagram / Meta" to "Instagram share origin surface telemetry tag"),
        "__coig_restricted" to ("Instagram / Meta" to "Instagram cross-origin cookie tracking parameter"),
        "btag" to ("Instagram / Meta" to "Meta browser tracking tag"),
        "xmt" to ("Meta / Threads" to "Meta Threads / Instagram cross-app share telemetry token"),
        "slof" to ("Meta / Threads" to "Meta Threads share log parameter"),

        // TikTok
        "_r" to ("TikTok" to "TikTok referral user identifier"),
        "_t" to ("TikTok" to "TikTok timestamp tracking token"),
        "tt_medium" to ("TikTok" to "TikTok marketing medium"),
        "tt_content" to ("TikTok" to "TikTok campaign variant tag"),
        "is_from_webapp" to ("TikTok" to "Device source telemetry"),
        "is_copy_url" to ("TikTok" to "TikTok copy-link action tracking flag"),
        "sender_device" to ("TikTok" to "Sender device type fingerprint"),
        "share_app_id" to ("TikTok" to "Shared client ID"),
        "share_item_id" to ("TikTok" to "Shared item tracking identifier"),
        "share_link_id" to ("TikTok" to "Unique share link tracking token"),
        "share_author_id" to ("TikTok" to "TikTok shared creator tracking identifier"),
        "social_share_type" to ("TikTok" to "TikTok external share target telemetry parameter"),
        "enter_from" to ("TikTok" to "TikTok navigation origin surface tracker"),
        "enter_method" to ("TikTok" to "TikTok share or click entry method tracker"),
        "checksum" to ("TikTok" to "Payload verification telemetry"),
        "sec_uid" to ("TikTok" to "Encrypted user tracking ID"),
        "sec_user_id" to ("TikTok" to "TikTok encrypted user profile tracking identifier"),
        "user_id" to ("TikTok" to "TikTok sharer user identifier"),
        "timestamp" to ("TikTok" to "TikTok share generation timestamp tracker"),
        "ug_source" to ("TikTok" to "User growth referral campaign"),
        "ugbiz_name" to ("TikTok" to "Business analytics tag"),
        "u_code" to ("TikTok" to "TikTok user profile share tracking code"),
        "preview_pb" to ("TikTok" to "TikTok share preview session token"),
        "ug_btm" to ("TikTok" to "TikTok user growth navigation tracking tag"),
        "ttclid" to ("TikTok Ads" to "TikTok Click Identifier for ad conversion"),

        // Twitter / X
        "twclid" to ("Twitter / X" to "Twitter Click Identifier for conversion tracking"),
        "ref_src" to ("Twitter / X" to "Referrer source tracking token"),
        "ref_url" to ("Twitter / X" to "Referrer origin URL token"),

        // YouTube & Spotify
        "si" to ("Media Telemetry" to "Tracking ID embedded into shared URLs"),
        "feature" to ("Media Telemetry" to "UI element that initiated the link share"),
        "app" to ("Media Telemetry" to "Application client variant identifier"),
        "embeds_referring_euri" to ("Media Telemetry" to "External embedding referrer domain"),
        "embeds_referring_origin" to ("Media Telemetry" to "External embedding origin domain"),
        "pp" to ("Media Telemetry" to "Playlist / preview telemetry"),
        "ab_channel" to ("YouTube Telemetry" to "YouTube channel attribution tracking parameter"),
        "attr_tag" to ("YouTube Telemetry" to "YouTube share attribution tag"),
        "start_radio" to ("YouTube Telemetry" to "Auto-generated YouTube radio mix session flag"),
        "rv" to ("YouTube Telemetry" to "Related video recommendation tracking token"),
        "nd" to ("Spotify" to "New device redirect token"),
        "context" to ("Spotify" to "Playback context identifier"),
        "pt" to ("Spotify" to "Spotify promotional share tracking token"),
        "pi" to ("Spotify" to "Spotify playlist/item share instance tracking identifier"),
        "dl_branch" to ("Spotify" to "Spotify Branch.io deep-link attribution flag"),

        // Amazon & E-Commerce
        "ref_" to ("Amazon" to "Amazon referral tracking code"),
        "ref" to ("Amazon" to "Amazon product browse referral source"),
        "tag" to ("Amazon" to "Amazon Associates affiliate tracking ID"),
        "linkCode" to ("Amazon" to "Amazon affiliate link generation code"),
        "pf_rd_r" to ("Amazon" to "Page framework request tracking"),
        "pf_rd_m" to ("Amazon" to "Page framework marketplace tag"),
        "pf_rd_t" to ("Amazon" to "Page framework template tracker"),
        "pf_rd_i" to ("Amazon" to "Page framework impression ID"),
        "pf_rd_p" to ("Amazon" to "Page framework placement ID"),
        "pf_rd_s" to ("Amazon" to "Page framework slot ID"),
        "pd_rd_r" to ("Amazon" to "Product detail recommendation request ID"),
        "pd_rd_w" to ("Amazon" to "Product detail recommendation widget"),
        "pd_rd_wg" to ("Amazon" to "Product detail recommendation widget group"),
        "crid" to ("Amazon" to "Customer request telemetry ID"),
        "sprefix" to ("Amazon" to "Search auto-complete prefix tracker"),
        "keywords" to ("Amazon" to "Search query tag on product pages"),
        "qid" to ("Amazon" to "Search result timestamp ID"),
        "sr" to ("Amazon" to "Search ranking position telemetry"),
        "dchild" to ("Amazon" to "Device child tracking token"),
        "social_share" to ("Amazon" to "Amazon mobile app share widget attribution tracker (e.g. cm_sw_r_apan_dp_...)"),
        "rsd" to ("Amazon" to "Amazon encrypted referral/session data payload (paired with edk)"),
        "edk" to ("Amazon" to "Amazon AWS KMS encrypted data key used to decrypt rsd tracking state"),
        "lv" to ("Amazon" to "Amazon list-view / shuffled storefront routing telemetry flag"),
        "channelId" to ("Amazon" to "Amazon internal marketing/app channel attribution identifier"),
        "plpRedirect" to ("Amazon" to "Amazon product listing page / mobile header fallback routing flag"),
        "ascsubtag" to ("Commerce Tracking" to "Sub-publisher affiliate tracking token"),
        "mkevt" to ("eBay" to "eBay marketing event identifier"),
        "mkcid" to ("eBay" to "eBay marketing channel identifier"),
        "mkrid" to ("eBay" to "eBay marketing campaign identifier"),
        "campid" to ("eBay" to "eBay partner network campaign ID"),
        "toolid" to ("eBay" to "eBay partner network tool identifier"),
        "customid" to ("eBay" to "eBay partner network custom tracking token"),
        "spm" to ("AliExpress" to "Site position model telemetry tracker"),
        "scm" to ("AliExpress" to "Smart content matching tracking token"),
        "pdp_npi" to ("AliExpress" to "Product detail page new pricing impression tracking"),

        // Microsoft / Bing, Yandex & Ad Network Click IDs
        "msclkid" to ("Microsoft Advertising" to "Bing / Microsoft Click Identifier"),
        "yclid" to ("Yandex" to "Yandex Direct Click Identifier"),
        "ymclid" to ("Yandex" to "Yandex Market Click Identifier"),
        "s_kwcid" to ("Adobe Analytics" to "Adobe search keyword click identifier"),
        "ef_id" to ("Adobe Advertising" to "Adobe Advertising Cloud click identifier"),
        "irclickid" to ("Impact Radius" to "Impact affiliate conversion click identifier"),
        "irgwc" to ("Impact Radius" to "Impact gateway click tracking parameter"),
        "sscid" to ("ShareASale" to "ShareASale affiliate tracking identifier"),
        "zanpid" to ("Awin / Zanox" to "Awin affiliate network tracking ID"),
        "epik" to ("Pinterest Ads" to "Pinterest Click Identifier for conversion attribution"),
        "sccid" to ("Snapchat Ads" to "Snapchat Click Identifier for ad conversion tracking"),
        "ndclid" to ("Nextdoor Ads" to "Nextdoor Click Identifier for ad attribution"),
        "tblci" to ("Taboola" to "Taboola Click Identifier for sponsored content tracking"),
        "dicbo" to ("Outbrain" to "Outbrain Click Identifier for native ad tracking"),
        "oborigurl" to ("Outbrain" to "Outbrain original referrer tracking parameter"),
        "guccounter" to ("Yahoo Telemetry" to "Yahoo consent redirect hop counter parameter"),
        "guce_referrer" to ("Yahoo Telemetry" to "Yahoo consent redirect origin referrer tracker"),
        "guce_referrer_sig" to ("Yahoo Telemetry" to "Yahoo consent redirect cryptographic signature tracker"),

        // Email & Marketing automation
        "mc_cid" to ("Mailchimp" to "Campaign identifier for subscriber tracking"),
        "mc_eid" to ("Mailchimp" to "Unique recipient email tracking ID"),
        "mkt_tok" to ("Marketo" to "Marketo recipient tracking token"),
        "_kx" to ("Klaviyo" to "Klaviyo encrypted subscriber tracking token"),
        "_ke" to ("Klaviyo" to "Klaviyo legacy email recipient tracking token"),
        "vero_id" to ("Vero" to "Vero email subscriber identity token"),
        "vero_conv" to ("Vero" to "Vero conversion action tracking"),
        "wickedid" to ("Wicked Reports" to "Multi-touch marketing tracking ID"),
        "hsCtaTracking" to ("HubSpot" to "HubSpot call-to-action click tracker"),
        "_hsenc" to ("HubSpot" to "HubSpot encrypted recipient token"),
        "_hsmi" to ("HubSpot" to "HubSpot email message identifier"),
        "ml_subscriber" to ("MailerLite" to "Subscriber tracking ID"),
        "ml_subscriber_hash" to ("MailerLite" to "Hashed subscriber identifier"),
        "spJobID" to ("Acoustic" to "Mailing job tracking identifier"),
        "spMailingID" to ("Acoustic" to "Mailing campaign ID"),
        "spReportId" to ("Acoustic" to "Telemetry reporting identifier"),

        // Analytics & OpenStat
        "pk_campaign" to ("Matomo / Piwik" to "Matomo campaign tracker"),
        "pk_kwd" to ("Matomo / Piwik" to "Matomo keyword tracker"),
        "piwik_campaign" to ("Matomo" to "Piwik campaign identifier"),
        "piwik_kwd" to ("Matomo" to "Piwik keyword identifier"),
        "matomo_campaign" to ("Matomo" to "Matomo campaign parameter"),
        "_openstat" to ("OpenStat" to "Russian marketing tracking token"),

        // Reddit & LinkedIn & Pinterest
        "share_id" to ("Reddit" to "Reddit share link tracking token"),
        "shrid" to ("Reddit" to "Reddit user share identity tracking token"),
        "rdt" to ("Reddit" to "Reddit tracking token"),
        "rdt_cid" to ("Reddit Ads" to "Reddit click identifier for conversion attribution"),
        "\$deep_link" to ("Reddit Telemetry" to "Reddit mobile deep-link redirect flag"),
        "correlation_id" to ("Reddit Telemetry" to "Reddit share redirect correlation identifier"),
        "ref_campaign" to ("Reddit Telemetry" to "Reddit referral campaign tracking token"),
        "ref_source" to ("Reddit Telemetry" to "Reddit referral source tracking token"),
        "_branch_match_id" to ("Branch.io / Reddit" to "Branch.io cross-platform deep-link attribution identifier"),
        "_branch_referrer" to ("Branch.io / Reddit" to "Branch.io encoded referrer attribution payload"),
        "post_fullname" to ("Reddit Telemetry" to "Reddit share redirect post fullname metadata parameter"),
        "chainedposts" to ("Reddit Telemetry" to "Reddit recommendation feed chain tracking parameter"),
        "trackingId" to ("LinkedIn" to "LinkedIn internal event tracking ID"),
        "refId" to ("LinkedIn" to "LinkedIn referral identifier"),
        "midToken" to ("LinkedIn" to "LinkedIn messaging tracking token"),
        "trk" to ("LinkedIn" to "LinkedIn navigation tracker"),
        "trkInfo" to ("LinkedIn" to "LinkedIn telemetry data token"),
        "li_fat_id" to ("LinkedIn Ads" to "LinkedIn First-Party Ad Tracking Identifier"),
        "lipi" to ("LinkedIn" to "LinkedIn page instance telemetry token"),
        "licu" to ("LinkedIn" to "LinkedIn click URL identifier"),
        "mx" to ("Twitter / X" to "Twitter / X marketing telemetry token"),
        "invite_code" to ("Pinterest" to "User invitation tracking token"),

        // Publisher / News Share Telemetry
        "smid" to ("Publisher Telemetry" to "New York Times / news social share tracking identifier"),
        "smtyp" to ("Publisher Telemetry" to "New York Times social media share type tracking token (e.g. cur)"),
        "smprod" to ("Publisher Telemetry" to "New York Times share client product telemetry token"),
        "shareType" to ("Publisher Telemetry" to "Financial Times / publisher share variant tracking token"),
        "emc" to ("Publisher Telemetry" to "Publisher email marketing campaign tracking token"),
        "campaign_id" to ("Publisher Telemetry" to "Publisher newsletter / push campaign identifier"),
        "instance_id" to ("Publisher Telemetry" to "Publisher newsletter dispatch instance identifier"),
        "segment_id" to ("Publisher Telemetry" to "Publisher audience segment tracking identifier"),
        "regi_id" to ("Publisher Telemetry" to "New York Times registered user telemetry identifier"),

        // Canonical / AMP parameters
        "amp" to ("AMP Canonicalizer" to "Accelerated Mobile Pages wrapper parameter"),
        "outputtype" to ("AMP Canonicalizer" to "AMP output format override parameter")
    )

    private val KNOWN_TRACKING_PARAMS_LOWER: Map<String, Pair<String, String>> by lazy {
        KNOWN_TRACKING_PARAMS.entries.associate { (k, v) -> k.lowercase() to v }
    }

    private val PARTIAL_URL_SCHEME_TOKENS = setOf(
        "http",
        "https",
        "http:",
        "https:",
        "http:/",
        "https:/",
        "http://",
        "https://",
        "fb",
        "fb:",
        "fb:/",
        "fb://",
        "intent",
        "intent:",
        "intent://",
        "www",
        "www."
    )

    fun containsLink(text: String): Boolean {
        return URL_REGEX.containsMatchIn(text)
    }

    /**
     * Returns true when the selected text is an incomplete URL scheme/prefix (such as "https"
     * or "https://") caused by Android's editable text word-boundary tokenizer stopping at
     * punctuation (`:` or `/`) on a double-tap or long-press.
     */
    fun isPartialUrlSelection(text: String): Boolean {
        val candidate = text.trim().lowercase()
        if (candidate.isEmpty() || containsLink(candidate)) return false
        if (candidate in PARTIAL_URL_SCHEME_TOKENS) return true
        return (candidate.startsWith("http://") || candidate.startsWith("https://") || candidate.startsWith("fb://")) &&
            candidate.substringAfter("://").isBlank()
    }

    fun extractLinks(text: String): List<String> {
        val bounded = text.take(UrlSecurityValidator.MAX_INPUT_LENGTH)
        return URL_REGEX.findAll(bounded).map { it.value.trim() }.toList()
    }

    /**
     * Asynchronously cleans text and expands TikTok, Facebook, and short redirect links.
     */
    suspend fun cleanTextAsync(
        inputText: String,
        context: Context? = null,
        enableFacebookWebView: Boolean = true,
        keepAmazonAffiliate: Boolean = false,
        includeAmazonProductName: Boolean = false,
        strictMode: Boolean = false,
        offlineOnlyMode: Boolean = false
    ): CleanResult {
        val trimmed = inputText.trim().take(UrlSecurityValidator.MAX_INPUT_LENGTH)
        val urls = extractLinks(trimmed)

        if (urls.isEmpty()) {
            return CleanResult(
                originalText = trimmed,
                cleanedText = trimmed,
                originalUrl = trimmed,
                cleanedUrl = trimmed,
                domain = "",
                strippedParams = emptyList(),
                bytesSaved = 0,
                percentReduction = 0,
                isEntireTextReplaced = true,
                expandedFromUrl = null,
                warningType = ExpansionWarningType.NONE
            )
        }

        if (offlineOnlyMode) {
            return cleanText(
                inputText = trimmed,
                keepAmazonAffiliate = keepAmazonAffiliate,
                includeAmazonProductName = includeAmazonProductName,
                strictMode = strictMode,
                offlineOnlyMode = true
            )
        }

        val primaryRawUrl = urls.first()
        val isFbShare = FacebookWebViewExpander.isFacebookShareLink(primaryRawUrl)

        var expandedPrimary = primaryRawUrl
        var wasExpanded = false
        var warningType = ExpansionWarningType.NONE
        var warningMessage: String? = null
        var blockedRedirectReason: String? = null
        val redirectHops = mutableListOf<RedirectHop>()

        if (isFbShare) {
            if (enableFacebookWebView && context != null) {
                val fbResult = FacebookWebViewExpander.expandFacebookShareLink(context, primaryRawUrl)
                if (fbResult.isSuccess) {
                    val resolved = fbResult.getOrThrow()
                    expandedPrimary = resolved
                    wasExpanded = true
                    redirectHops.add(
                        RedirectHop(
                            step = 1,
                            url = primaryRawUrl,
                            host = UrlSecurityValidator.extractHost(primaryRawUrl),
                            mechanism = "Original"
                        )
                    )
                    redirectHops.add(
                        RedirectHop(
                            step = 2,
                            url = resolved,
                            host = UrlSecurityValidator.extractHost(resolved),
                            mechanism = "Meta Deep-Link / WebView Permalink"
                        )
                    )
                } else {
                    val err = fbResult.exceptionOrNull()
                    if (err is SecurityException) {
                        blockedRedirectReason = err.message
                        warningType = ExpansionWarningType.RED_SECURITY_BLOCKED
                        warningMessage = err.message
                    } else {
                        warningType = ExpansionWarningType.RED_FACEBOOK_FAILED
                        warningMessage = "Facebook share link could not be expanded to a permalink (requires login session or post is restricted). Tracking parameters were still purged."
                    }
                }
            } else {
                warningType = ExpansionWarningType.RED_FACEBOOK_FAILED
                warningMessage = "Facebook share link could not be expanded (Deep WebView Expansion is disabled in settings). Tracking parameters were still purged."
            }
        } else if (UrlExpander.shouldExpand(primaryRawUrl)) {
            val detailed = UrlExpander.expandUrlDetailed(primaryRawUrl)
            expandedPrimary = detailed.finalUrl
            wasExpanded = detailed.wasRedirected
            blockedRedirectReason = detailed.blockedReason
            redirectHops.addAll(detailed.hops)

            if (detailed.blockedReason != null) {
                warningType = ExpansionWarningType.RED_SECURITY_BLOCKED
                warningMessage = detailed.blockedReason
            } else if (detailed.failedToRedirect && detailed.isOpaqueShortener) {
                warningType = ExpansionWarningType.ORANGE_UNEXPANDED_SHORTLINK
                warningMessage = "Shortlink could not be expanded via network. Opaque tracking IDs may remain inside the shortener slug. Proceed with caution."
            }
        }

        var cleanedPrimary = cleanSingleUrl(
            rawUrl = expandedPrimary,
            keepAmazonAffiliate = keepAmazonAffiliate,
            includeAmazonProductName = includeAmazonProductName,
            strictMode = strictMode,
            externalBlockedReason = blockedRedirectReason
        )
        if (cleanedPrimary.expandedFromUrl != null) {
            wasExpanded = true
            if (redirectHops.isEmpty()) {
                redirectHops.addAll(cleanedPrimary.redirectHops)
            }
        }

        // Tracker-free Amazon product name lookup for bare /dp/<ASIN> URLs (only after all trackers are stripped)
        if (includeAmazonProductName &&
            blockedRedirectReason == null &&
            isBareAmazonProductUrl(cleanedPrimary.cleanedUrl)
        ) {
            val fetchedSlug = UrlExpander.fetchAmazonProductSlug(cleanedPrimary.cleanedUrl)
            if (!fetchedSlug.isNullOrBlank()) {
                val enrichedUrl = applyAmazonProductSlug(cleanedPrimary.cleanedUrl, fetchedSlug)
                if (enrichedUrl != cleanedPrimary.cleanedUrl) {
                    if (redirectHops.isEmpty()) {
                        redirectHops.add(
                            RedirectHop(
                                step = 1,
                                url = primaryRawUrl,
                                host = UrlSecurityValidator.extractHost(primaryRawUrl),
                                mechanism = "Original"
                            )
                        )
                    }
                    redirectHops.add(
                        RedirectHop(
                            step = redirectHops.size + 1,
                            url = enrichedUrl,
                            host = cleanedPrimary.domain,
                            mechanism = "Amazon Product Name Lookup"
                        )
                    )
                    cleanedPrimary = cleanedPrimary.copy(
                        cleanedUrl = enrichedUrl,
                        cleanedText = enrichedUrl
                    )
                }
            }
        }

        var updatedText = trimmed
        val totalStripped = mutableListOf<StrippedParam>()
        totalStripped.addAll(cleanedPrimary.strippedParams)

        var networkExpansionsUsed = if (isFbShare || UrlExpander.shouldExpand(primaryRawUrl)) 1 else 0

        for (url in urls) {
            val expanded = if (url == primaryRawUrl) {
                expandedPrimary
            } else if (networkExpansionsUsed < UrlSecurityValidator.MAX_NETWORK_EXPANSIONS_PER_INPUT && UrlExpander.shouldExpand(url)) {
                networkExpansionsUsed++
                UrlExpander.expandUrl(url)
            } else {
                UrlExpander.unwrapOfflineRedirects(url)
            }
            val cleaned = if (url == primaryRawUrl) {
                cleanedPrimary
            } else {
                cleanSingleUrl(
                    rawUrl = expanded,
                    keepAmazonAffiliate = keepAmazonAffiliate,
                    includeAmazonProductName = includeAmazonProductName,
                    strictMode = strictMode
                )
            }
            if (url != primaryRawUrl) {
                totalStripped.addAll(cleaned.strippedParams)
            }
            updatedText = updatedText.replace(url, cleaned.cleanedUrl)
        }

        val isSingleUrl = trimmed == primaryRawUrl
        val bytesSaved = (trimmed.length - updatedText.length).coerceAtLeast(0)
        val percent = if (trimmed.isNotEmpty()) {
            ((bytesSaved.toDouble() / trimmed.length.toDouble()) * 100).toInt().coerceIn(0, 100)
        } else 0

        val finalWarningType = if (warningType != ExpansionWarningType.NONE) warningType else cleanedPrimary.warningType
        val finalWarningMessage = warningMessage ?: cleanedPrimary.warningMessage

        return CleanResult(
            originalText = trimmed,
            cleanedText = updatedText,
            originalUrl = primaryRawUrl,
            cleanedUrl = cleanedPrimary.cleanedUrl,
            domain = cleanedPrimary.domain,
            strippedParams = totalStripped.distinctBy { it.key },
            bytesSaved = bytesSaved,
            percentReduction = percent,
            isEntireTextReplaced = isSingleUrl,
            expandedFromUrl = if (wasExpanded) primaryRawUrl else null,
            warningType = finalWarningType,
            warningMessage = finalWarningMessage,
            isFacebookShareLink = isFbShare,
            securityAdvisories = cleanedPrimary.securityAdvisories,
            isOfflineDeferredShortlink = false,
            redirectHops = redirectHops
        )
    }

    /**
     * Synchronous cleaning (or Offline-Only Mode cleaning).
     */
    fun cleanText(
        inputText: String,
        keepAmazonAffiliate: Boolean = false,
        includeAmazonProductName: Boolean = false,
        strictMode: Boolean = false,
        offlineOnlyMode: Boolean = false
    ): CleanResult {
        val trimmed = inputText.trim().take(UrlSecurityValidator.MAX_INPUT_LENGTH)
        val urls = extractLinks(trimmed)

        if (urls.isEmpty()) {
            return CleanResult(
                originalText = trimmed,
                cleanedText = trimmed,
                originalUrl = trimmed,
                cleanedUrl = trimmed,
                domain = "",
                strippedParams = emptyList(),
                bytesSaved = 0,
                percentReduction = 0,
                isEntireTextReplaced = true,
                expandedFromUrl = null
            )
        }

        val primaryRawUrl = urls.first()
        val offlineDetail = UrlExpander.unwrapOfflineRedirectsDetailed(primaryRawUrl)
        val offlineUnwrapped = offlineDetail.url
        val wasExpanded = offlineUnwrapped != primaryRawUrl
        val cleanedPrimary = cleanSingleUrl(
            rawUrl = offlineUnwrapped,
            keepAmazonAffiliate = keepAmazonAffiliate,
            includeAmazonProductName = includeAmazonProductName,
            strictMode = strictMode,
            externalBlockedReason = offlineDetail.blockedReason
        )

        val hops = mutableListOf<RedirectHop>()
        if (wasExpanded) {
            hops.add(
                RedirectHop(
                    step = 1,
                    url = primaryRawUrl,
                    host = UrlSecurityValidator.extractHost(primaryRawUrl),
                    mechanism = "Original"
                )
            )
            hops.add(
                RedirectHop(
                    step = 2,
                    url = offlineUnwrapped,
                    host = UrlSecurityValidator.extractHost(offlineUnwrapped),
                    mechanism = offlineDetail.mechanism ?: "Offline Shim"
                )
            )
        }

        var updatedText = trimmed
        val totalStripped = mutableListOf<StrippedParam>()
        totalStripped.addAll(cleanedPrimary.strippedParams)

        for (url in urls) {
            val unwrapped = if (url == primaryRawUrl) offlineUnwrapped else UrlExpander.unwrapOfflineRedirects(url)
            val cleaned = if (url == primaryRawUrl) {
                cleanedPrimary
            } else {
                cleanSingleUrl(
                    rawUrl = unwrapped,
                    keepAmazonAffiliate = keepAmazonAffiliate,
                    includeAmazonProductName = includeAmazonProductName,
                    strictMode = strictMode
                )
            }
            if (url != primaryRawUrl) {
                totalStripped.addAll(cleaned.strippedParams)
            }
            updatedText = updatedText.replace(url, cleaned.cleanedUrl)
        }

        val isSingleUrl = trimmed == primaryRawUrl
        val bytesSaved = (trimmed.length - updatedText.length).coerceAtLeast(0)
        val percent = if (trimmed.isNotEmpty()) {
            ((bytesSaved.toDouble() / trimmed.length.toDouble()) * 100).toInt().coerceIn(0, 100)
        } else 0

        val isFbShare = FacebookWebViewExpander.isFacebookShareLink(primaryRawUrl)
        val needsNetworkExpansion = isFbShare || UrlExpander.shouldExpand(offlineUnwrapped)
        val isDeferred = offlineOnlyMode && needsNetworkExpansion

        val warningType = when {
            cleanedPrimary.warningType != ExpansionWarningType.NONE -> cleanedPrimary.warningType
            isDeferred -> ExpansionWarningType.ORANGE_UNEXPANDED_SHORTLINK
            else -> ExpansionWarningType.NONE
        }
        val warningMessage = when {
            cleanedPrimary.warningMessage != null -> cleanedPrimary.warningMessage
            isDeferred -> "Offline-Only Mode is active: network redirect expansion was skipped to prevent outbound network connections. Tap 'Expand Shortlink Now' below if you trust this link."
            else -> null
        }

        return CleanResult(
            originalText = trimmed,
            cleanedText = updatedText,
            originalUrl = primaryRawUrl,
            cleanedUrl = cleanedPrimary.cleanedUrl,
            domain = cleanedPrimary.domain,
            strippedParams = totalStripped.distinctBy { it.key },
            bytesSaved = bytesSaved,
            percentReduction = percent,
            isEntireTextReplaced = isSingleUrl,
            expandedFromUrl = if (wasExpanded) primaryRawUrl else null,
            warningType = warningType,
            warningMessage = warningMessage,
            isFacebookShareLink = isFbShare,
            securityAdvisories = cleanedPrimary.securityAdvisories,
            isOfflineDeferredShortlink = isDeferred,
            redirectHops = hops
        )
    }

    fun cleanSingleUrl(
        rawUrl: String,
        keepAmazonAffiliate: Boolean = false,
        includeAmazonProductName: Boolean = false,
        strictMode: Boolean = false,
        externalBlockedReason: String? = null
    ): CleanResult {
        val trimmedRaw = rawUrl.trim()
        val offlineDetail = UrlExpander.unwrapOfflineRedirectsDetailed(trimmedRaw)
        val unwrappedUrl = offlineDetail.url
        val wasOfflineUnwrapped = unwrappedUrl != trimmedRaw
        val blockedReason = externalBlockedReason ?: offlineDetail.blockedReason

        val (sanitizedUrl, strippedUserInfo) = UrlSecurityValidator.stripUserInfoIfPresent(unwrappedUrl)

        val uri = try {
            Uri.parse(sanitizedUrl)
        } catch (_: Exception) {
            return CleanResult(
                originalText = rawUrl,
                cleanedText = rawUrl,
                originalUrl = rawUrl,
                cleanedUrl = rawUrl,
                domain = "",
                strippedParams = emptyList(),
                bytesSaved = 0,
                percentReduction = 0,
                isEntireTextReplaced = true,
                expandedFromUrl = null
            )
        }

        val host = UrlSecurityValidator.extractHost(sanitizedUrl).ifEmpty { uri.host?.lowercase().orEmpty() }
        val strippedParams = mutableListOf<StrippedParam>()

        if (wasOfflineUnwrapped && offlineDetail.mechanism != null) {
            strippedParams.add(
                StrippedParam(
                    key = "redirect_wrapper",
                    value = UrlSecurityValidator.extractHost(trimmedRaw).ifEmpty { "wrapper" },
                    category = offlineDetail.mechanism,
                    description = "Unwrapped canonical destination URL from redirect/AMP wrapper"
                )
            )
        }

        if (!strippedUserInfo.isNullOrBlank()) {
            strippedParams.add(
                StrippedParam(
                    key = "userInfo@",
                    value = strippedUserInfo,
                    category = "Security / Anti-Phishing",
                    description = "Stripped embedded URL authority credentials (user@host phishing vector)"
                )
            )
        }

        val newUriBuilder = uri.buildUpon().clearQuery()
        val queryParamNames = try {
            uri.queryParameterNames
        } catch (_: Exception) {
            emptySet()
        }

        for (param in queryParamNames) {
            val lowerParam = param.lowercase()
            val values = uri.getQueryParameters(param)
            val firstValue = values.firstOrNull().orEmpty()

            val shouldStrip = isTrackingParam(
                paramName = lowerParam,
                paramValue = firstValue,
                host = host,
                path = uri.path.orEmpty(),
                keepAmazonAffiliate = keepAmazonAffiliate,
                strictMode = strictMode
            )

            if (shouldStrip) {
                val info = KNOWN_TRACKING_PARAMS[param]
                    ?: KNOWN_TRACKING_PARAMS_LOWER[lowerParam]
                    ?: guessParamCategory(lowerParam, host)
                strippedParams.add(
                    StrippedParam(
                        key = param,
                        value = firstValue,
                        category = info.first,
                        description = info.second
                    )
                )
            } else {
                for (v in values) {
                    newUriBuilder.appendQueryParameter(param, v)
                }
            }
        }

        var cleanedUri = newUriBuilder.build()

        // Strip trailing /amp or /amp/ path segments on news/article URLs
        cleanedUri = cleanAmpPathSuffix(cleanedUri, strippedParams)

        // Normalize Amazon product paths (/Product-Title/dp/ASIN/ref=... -> /dp/ASIN or /<Slug>/dp/ASIN)
        if (isAmazonHost(host)) {
            cleanedUri = cleanAmazonPath(cleanedUri, strippedParams, includeAmazonProductName)
        }

        var cleanedUrlString = cleanedUri.toString()

        if (cleanedUrlString.endsWith("?")) {
            cleanedUrlString = cleanedUrlString.dropLast(1)
        }

        val advisories = UrlSecurityValidator.analyzeSecurityRisks(
            url = cleanedUrlString,
            strippedUserInfo = strippedUserInfo,
            blockedRedirectReason = blockedReason
        )

        val hops = if (wasOfflineUnwrapped) {
            listOf(
                RedirectHop(
                    step = 1,
                    url = trimmedRaw,
                    host = UrlSecurityValidator.extractHost(trimmedRaw),
                    mechanism = "Original"
                ),
                RedirectHop(
                    step = 2,
                    url = unwrappedUrl,
                    host = host,
                    mechanism = offlineDetail.mechanism ?: "Offline Shim"
                )
            )
        } else {
            emptyList()
        }

        val bytesSaved = (rawUrl.length - cleanedUrlString.length).coerceAtLeast(0)
        val percent = if (rawUrl.isNotEmpty()) {
            ((bytesSaved.toDouble() / rawUrl.length.toDouble()) * 100).toInt().coerceIn(0, 100)
        } else 0

        return CleanResult(
            originalText = rawUrl,
            cleanedText = cleanedUrlString,
            originalUrl = rawUrl,
            cleanedUrl = cleanedUrlString,
            domain = host,
            strippedParams = strippedParams,
            bytesSaved = bytesSaved,
            percentReduction = percent,
            isEntireTextReplaced = true,
            expandedFromUrl = if (wasOfflineUnwrapped) trimmedRaw else null,
            warningType = if (blockedReason != null) ExpansionWarningType.RED_SECURITY_BLOCKED else ExpansionWarningType.NONE,
            warningMessage = blockedReason,
            securityAdvisories = advisories,
            redirectHops = hops
        )
    }

    fun isInstagramMediaPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return INSTAGRAM_MEDIA_PATH_REGEX.matches(path)
    }

    private fun isTrackingParam(
        paramName: String,
        paramValue: String,
        host: String,
        path: String,
        keepAmazonAffiliate: Boolean,
        strictMode: Boolean
    ): Boolean {
        if (keepAmazonAffiliate && (paramName == "tag" || paramName == "linkcode")) {
            return false
        }

        // Protect publisher subscriber gift-article unlock tokens across all cleaning modes (including Strict Mode)
        if (GiftPublisherRegistry.isProtectedGiftParam(host, paramName, paramValue)) {
            return false
        }

        // Only strip outputType when it's an AMP override (outputType=amp)
        if (paramName == "outputtype") {
            return paramValue.equals("amp", ignoreCase = true)
        }

        // On Instagram media permalinks (/reel/, /reels/, /p/, /tv/), strip all query parameters
        // except img_index (which selects a specific carousel slide). This defeats rotating
        // 4-letter Instagram tracking keys like knvt, exln, obrf, vrfl, etc.
        if (host.contains("instagram.com") && isInstagramMediaPath(path)) {
            return paramName != "img_index"
        }

        // On Amazon hosts, 'smid' is Seller Merchant ID (never NYT publisher share telemetry).
        // On Amazon product detail pages (/dp/<ASIN>, /gp/product/<ASIN>, /gp/aw/d/<ASIN>),
        // apply strict allowlist sanitization: preserve seller-offer selectors (smid, m, aod)
        // and optional affiliate tags (handled above), and strip all other parameters.
        if (isAmazonHost(host)) {
            if (isAmazonProductPath(path)) {
                return paramName !in AMAZON_PRODUCT_ALLOWED_PARAMS
            }
            if (paramName == "smid") {
                return false
            }
            if (paramName == "social_share" || paramName == "rsd" || paramName == "edk" ||
                paramName == "lv" || paramName == "channelid" || paramName == "plpredirect"
            ) {
                return true
            }
        }

        if (KNOWN_TRACKING_PARAMS_LOWER.containsKey(paramName) && paramName !in HOST_SCOPED_ONLY_PARAMS) {
            return true
        }

        // Google Search copy-link & result telemetry parameters
        if (host.contains("google.")) {
            if (paramName == "ved" || paramName == "ei" || paramName == "sxsrf" ||
                paramName == "sca_esv" || paramName == "uact" || paramName == "gws_rd"
            ) {
                return true
            }
        }

        // Twitter / X share ID parameter 's', 't', or 'mx'
        if ((host.contains("twitter.com") || host.contains("x.com")) && (paramName == "s" || paramName == "t" || paramName == "mx")) {
            return true
        }

        // Facebook tracking parameters
        if (host.contains("facebook.com") || host.contains("fb.com")) {
            if (paramName == "mibextid" || paramName == "rdid" || paramName == "rc" ||
                paramName == "share_url" || paramName.startsWith("__tn") || paramName.startsWith("__cft")
            ) {
                return true
            }
        }

        // Instagram tracking parameters (for non-media paths such as profiles or stories)
        if (host.contains("instagram.com")) {
            if (paramName == "knvt" || paramName == "exln" || paramName == "obrf" ||
                paramName == "vrfl" || paramName == "srtk" || paramName == "cplk" ||
                paramName == "dlrf" || paramName == "mdxt" || paramName == "ig_rid" ||
                paramName == "ig_mid" || paramName == "ig_web_copy_link" ||
                paramName == "ig_web_button_share_sheet" || paramName == "funlid" ||
                paramName == "source_surface" || paramName == "e" ||
                paramName == "__coig_restricted" || paramName == "btag" ||
                paramName == "igsh" || paramName == "igshid"
            ) {
                return true
            }
        }

        // Threads tracking parameters (threads.com and threads.net)
        if (host.contains("threads.net") || host.contains("threads.com")) {
            if (paramName == "xmt" || paramName == "slof" || paramName == "igsh" ||
                paramName == "igshid" || paramName == "knvt"
            ) {
                return true
            }
        }

        // Spotify share parameters
        if (host.contains("spotify.com") || host == "spotify.link") {
            if (paramName == "pt" || paramName == "pi" || paramName == "dl_branch" ||
                paramName == "si" || paramName == "nd" || paramName == "context"
            ) {
                return true
            }
        }

        // Reddit tracking parameters
        if (host.contains("reddit.com") || host == "redd.it") {
            if (paramName == "shrid" || paramName == "share_id" || paramName == "rdt" ||
                paramName == "rdt_cid" || paramName == "\$deep_link" || paramName == "%24deep_link" ||
                paramName == "deep_link" || paramName == "correlation_id" || paramName == "ref_campaign" ||
                paramName == "ref_source" || paramName == "ref" || paramName == "_branch_match_id" ||
                paramName == "_branch_referrer" || paramName == "post_fullname" ||
                paramName == "chainedposts"
            ) {
                return true
            }
        }

        // Substack referral tracking
        if (host.contains("substack.com") && paramName == "r") {
            return true
        }

        // TikTok tracking parameters
        if (host.contains("tiktok.com") || host.contains("douyin.com")) {
            if (paramName == "_r" || paramName == "_t" || paramName.startsWith("tt_") ||
                paramName == "is_from_webapp" || paramName == "is_copy_url" ||
                paramName == "sender_device" || paramName == "share_app_id" ||
                paramName == "share_item_id" || paramName == "share_link_id" ||
                paramName == "share_author_id" || paramName == "social_share_type" ||
                paramName == "enter_from" || paramName == "enter_method" ||
                paramName == "checksum" || paramName == "sec_uid" ||
                paramName == "sec_user_id" || paramName == "user_id" ||
                paramName == "timestamp" || paramName.startsWith("ug_") ||
                paramName == "u_code" || paramName == "preview_pb" || paramName == "ttclid"
            ) {
                return true
            }
        }

        // LinkedIn tracking parameters
        if (host.contains("linkedin.com")) {
            if (paramName == "trackingid" || paramName == "refid" || paramName == "midtoken" ||
                paramName == "trk" || paramName == "trkinfo" || paramName == "li_fat_id" ||
                paramName == "lipi" || paramName == "licu"
            ) {
                return true
            }
        }

        // New York Times / The Athletic share & navigation telemetry
        if (host.contains("nytimes.com") || host.contains("theathletic.com")) {
            if (paramName == "smtyp" || paramName == "smprod" || paramName == "smid" ||
                paramName == "ugrp" || paramName == "te" || paramName == "nl" ||
                paramName == "module" || paramName == "pgtype" || paramName == "action" ||
                paramName == "region" || paramName == "variant" || paramName == "user_id"
            ) {
                return true
            }
        }

        // News publisher share & referral tracking tokens (gift tokens already protected above)
        if (host.contains("wsj.com") || host.contains("barrons.com")) {
            if (paramName == "reflink" || paramName == "mod" || paramName.startsWith("gaa_")) {
                return true
            }
        }
        if (host.contains("washingtonpost.com")) {
            if (paramName == "wpisrc" || paramName == "wpmk" || paramName == "itid" || paramName == "tid") {
                return true
            }
        }
        if (host.contains("bloomberg.com")) {
            if (paramName == "sref" || paramName == "srnd" || paramName == "leadsource" || paramName == "embedded-checkout") {
                return true
            }
        }
        if (host.contains("theatlantic.com") || host.contains("newyorker.com") ||
            host.contains("wired.com") || host.contains("vanityfair.com")
        ) {
            if (paramName == "mbid" || paramName == "social_type" || paramName == "referral") {
                return true
            }
        }

        // Wildcard prefixes
        if (paramName.startsWith("utm_") ||
            paramName.startsWith("fb_") ||
            paramName.startsWith("pf_rd_") ||
            paramName.startsWith("pd_rd_") ||
            paramName.startsWith("ga_") ||
            paramName.startsWith("_ga") ||
            paramName.startsWith("pk_") ||
            paramName.startsWith("piwik_") ||
            paramName.startsWith("matomo_") ||
            paramName.startsWith("vero_") ||
            paramName.startsWith("ml_") ||
            paramName.startsWith("sp_")
        ) {
            return true
        }

        if (strictMode) {
            if (paramName.length >= 20 || paramName.contains("token") || paramName.contains("track")) {
                return true
            }
        }

        return false
    }

    private fun guessParamCategory(paramName: String, host: String): Pair<String, String> {
        return when {
            paramName.startsWith("utm_") -> "Marketing / UTM" to "Marketing campaign telemetry"
            paramName.startsWith("fb_") || host.contains("facebook.com") -> "Meta / Facebook" to "Facebook tracking token"
            host.contains("instagram.com") -> "Instagram / Meta" to "Instagram share and user tracking token"
            host.contains("threads.net") || host.contains("threads.com") -> "Meta / Threads" to "Threads share and attribution token"
            paramName.startsWith("pf_rd_") || paramName.startsWith("pd_rd_") -> "Amazon Telemetry" to "Amazon recommendation pipeline tracker"
            paramName.startsWith("ga_") || paramName.startsWith("_ga") -> "Google Analytics" to "Google Analytics client tracker"
            host.contains("tiktok.com") -> "TikTok Telemetry" to "TikTok user share tracker"
            host.contains("spotify.com") -> "Spotify" to "Spotify share tracking parameter"
            host.contains("reddit.com") -> "Reddit Telemetry" to "Reddit share tracking token"
            host.contains("linkedin.com") -> "LinkedIn Telemetry" to "LinkedIn attribution tracking token"
            host.contains("ebay.") -> "eBay Marketing" to "eBay partner and campaign identifier"
            host.contains("aliexpress.") -> "AliExpress Telemetry" to "AliExpress site position tracker"
            host.contains("amazon.") -> "Amazon Telemetry" to "Amazon product tracking parameter"
            host.contains("youtube.") || host.contains("youtu.be") -> "YouTube Telemetry" to "YouTube playback tracker"
            else -> "Tracking Parameter" to "Third-party telemetry identifier"
        }
    }

    fun isAmazonHost(host: String): Boolean {
        val normalized = host.lowercase()
        if (normalized == "a.co") return true
        return AMAZON_APEX_DOMAINS.any { apex ->
            normalized == apex || normalized.endsWith(".$apex")
        }
    }

    fun isAmazonProductPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return AMAZON_PRODUCT_PATH_REGEX.matches(path)
    }

    fun extractAmazonAsin(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val match = AMAZON_PRODUCT_PATH_REGEX.matchEntire(path) ?: return null
        return match.groupValues[2].uppercase()
    }

    fun extractAmazonExistingSlug(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val match = AMAZON_PRODUCT_PATH_REGEX.matchEntire(path) ?: return null
        val prefix = match.groupValues[1]
        if (prefix.isBlank()) return null
        val segments = prefix.split('/').filter { it.isNotBlank() }
        val candidate = segments.lastOrNull { seg ->
            seg.lowercase() !in AMAZON_SLUG_IGNORED_SEGMENTS
        } ?: return null
        return normalizeAmazonProductSlug(candidate)
    }

    /**
     * Normalizes a raw Amazon product title or URL path segment into a clean, readable,
     * URL-safe hyphenated slug capped on a word boundary.
     */
    fun normalizeAmazonProductSlug(rawText: String, maxLength: Int = 70): String? {
        if (rawText.isBlank()) return null
        val decoded = try {
            java.net.URLDecoder.decode(rawText.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            rawText
        }
        val cleaned = decoded
            .replace("'", "")
            .replace("\u2019", "")
            .replace(Regex("[^A-Za-z0-9]+"), "-")
            .trim('-')

        if (cleaned.length < 3) return null
        if (cleaned.all { it.isDigit() || it == '-' }) return null
        if (cleaned.lowercase() in AMAZON_SLUG_REJECTED_NORMALIZED) return null

        if (cleaned.length <= maxLength) return cleaned

        val truncated = cleaned.take(maxLength)
        val lastHyphen = truncated.lastIndexOf('-')
        val bounded = if (lastHyphen >= 16) truncated.substring(0, lastHyphen) else truncated
        return bounded.trim('-').takeIf { it.length >= 3 }
    }

    /**
     * Returns true when [url] is an Amazon product detail link (/dp/<ASIN>, /gp/product/<ASIN>,
     * /gp/aw/d/<ASIN>) that does not yet carry a readable product name slug in its path.
     */
    fun isBareAmazonProductUrl(url: String): Boolean {
        return try {
            val uri = Uri.parse(url.trim())
            val host = UrlSecurityValidator.extractHost(url).ifEmpty { uri.host?.lowercase().orEmpty() }
            val path = uri.path.orEmpty()
            host != "a.co" && isAmazonHost(host) && isAmazonProductPath(path) && extractAmazonExistingSlug(path) == null
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Applies a normalized product slug to a canonical Amazon product URL, preserving scheme,
     * host, allowed query parameters (such as smid/m/aod/tag), and fragment.
     */
    fun applyAmazonProductSlug(url: String, slug: String): String {
        val normalizedSlug = normalizeAmazonProductSlug(slug) ?: return url
        return try {
            val uri = Uri.parse(url.trim())
            val host = UrlSecurityValidator.extractHost(url).ifEmpty { uri.host?.lowercase().orEmpty() }
            if (!isAmazonHost(host)) return url
            val asin = extractAmazonAsin(uri.path) ?: return url
            val targetPath = "/$normalizedSlug/dp/$asin"
            if (uri.path == targetPath) return url
            uri.buildUpon().path(targetPath).build().toString().removeSuffix("?")
        } catch (_: Exception) {
            url
        }
    }

    private fun cleanAmpPathSuffix(uri: Uri, strippedParams: MutableList<StrippedParam>): Uri {
        val path = uri.path ?: return uri
        if (path.length > 5 && (path.endsWith("/amp", ignoreCase = true) || path.endsWith("/amp/", ignoreCase = true))) {
            val trimmedPath = path.trimEnd('/').removeSuffix("/amp").removeSuffix("/AMP")
            if (trimmedPath.isNotEmpty()) {
                strippedParams.add(
                    StrippedParam(
                        key = "/amp",
                        value = path,
                        category = "AMP Canonicalizer",
                        description = "Removed trailing /amp path suffix to restore canonical article URL"
                    )
                )
                return uri.buildUpon().path(trimmedPath).build()
            }
        }
        return uri
    }

    private fun cleanAmazonPath(
        uri: Uri,
        strippedParams: MutableList<StrippedParam>,
        includeAmazonProductName: Boolean = false
    ): Uri {
        val path = uri.path ?: return uri

        val asin = extractAmazonAsin(path)
        if (asin != null) {
            val existingSlug = if (includeAmazonProductName) extractAmazonExistingSlug(path) else null
            val canonicalPath = if (existingSlug != null) "/$existingSlug/dp/$asin" else "/dp/$asin"

            if (path != canonicalPath && path != "$canonicalPath/") {
                val refIndex = path.indexOf("/ref=")
                if (existingSlug != null && refIndex > 0) {
                    strippedParams.add(
                        StrippedParam(
                            key = "ref=",
                            value = path.substring(refIndex),
                            category = "Amazon Telemetry",
                            description = "Stripped embedded /ref= path referral tracker while preserving product name"
                        )
                    )
                } else {
                    strippedParams.add(
                        StrippedParam(
                            key = "amazon_path_slug",
                            value = path,
                            category = "Amazon Canonicalizer",
                            description = if (existingSlug != null) {
                                "Normalized product path to readable /$existingSlug/dp/$asin"
                            } else {
                                "Condensed verbose product path & ref= slug to canonical /dp/$asin"
                            }
                        )
                    )
                }
                return uri.buildUpon().path(canonicalPath).build()
            }
        }

        val refIndex = path.indexOf("/ref=")
        if (refIndex > 0) {
            val cleanPath = path.substring(0, refIndex)
            strippedParams.add(
                StrippedParam(
                    key = "ref=",
                    value = path.substring(refIndex),
                    category = "Amazon Telemetry",
                    description = "Stripped embedded /ref= path referral tracker"
                )
            )
            return uri.buildUpon().path(cleanPath).build()
        }
        return uri
    }
}
