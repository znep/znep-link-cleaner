# ZnepLinkCleaner (`com.znep.linkcleaner`) — v41.0 (Build 41)

> **[ VIBE-CODED PROOF OF CONCEPT ]**
> **ZnepLinkCleaner** is a 100% vibe-coded proof of concept Android application and web portal ([https://linkcleaner.znep.com](https://linkcleaner.znep.com)) with public source & prompt-tracked Git history at **[https://github.com/znep/znep-link-cleaner](https://github.com/znep/znep-link-cleaner)**. Built iteratively through natural-language prompts in Google AI Studio, every prompt that modified the application and its corresponding changes are permanently recorded in each separate Git commit message, this `README.md`, `CHANGELOG.md`, `ReleaseNotes.kt`, the in-app **Protection / Rules** tab, and on the public web portal (`index.html` & `repo.html`).

---

## License, AI-Authorship & Brand Notice (`MIT-0`)

- **Code License (`MIT-0`)**: Released under the OSI-approved **[MIT No Attribution (`MIT-0`)](LICENSE)** license — a public-domain-style permissive license with no attribution requirement and an explicit **AS-IS / no-warranty / no-liability** disclaimer.
- **AI-Authorship & Provenance**: Because ZnepLinkCleaner is a vibe-coded proof of concept and the copyright status of AI-generated code varies by jurisdiction, `MIT-0` applies to the fullest extent of any copyrightable human architecture, curation, or edits, while no copyright claim is asserted over purely AI-generated output. In all cases, the software is provided strictly **"AS IS"** without warranty or liability.
- **Trademark & Brand Reservation**: See **[`NOTICE`](NOTICE)**. The `MIT-0` code license does **not** grant trademark or brand rights to **`ZnepLinkCleaner`**, the **`Zlc`** logo/monogram, **`znep.com`**, **`linkcleaner.znep.com`**, or **`com.znep.linkcleaner`**, which remain reserved by Marc Slemko. Forks should use their own name, icon, and package identifier (truthful factual references like *"based on ZnepLinkCleaner"* are welcome).

---

## Standing Maintenance Rules (Mandatory)
1. **Always Include Full Release History & Prompts**: Every modification to the app must add a new version entry to `ReleaseNotes.kt`, `README.md`, `CHANGELOG.md`, `download_portal/index.html`, and `download_portal/repo.html`, including the exact `userPrompt` that triggered the change, while preserving all prior releases (`v1.0.0` – `v41.0`+).
2. **Preserve Vibe-Coded Proof of Concept Messaging**: Maintain clear messaging in the app, GitHub repository, and web portal that this project is a vibe-coded proof of concept.
3. **Host Public Web Portal on GitHub Pages (Zero-Token GitHub Actions)**: Serve `https://linkcleaner.znep.com` directly via GitHub Pages and GitHub Releases automated by `.github/workflows/release-and-pages.yml` (no local container web server or container PAT), with the portal APK download linking directly to `ZnepLinkCleaner-v<version>.apk`.
4. **Public GitHub Repo (`https://github.com/znep/znep-link-cleaner`) & Automated Prompt-Tracked Releases**: Pushing `main` triggers GitHub Actions to auto-extract the latest `User Prompt:` and `Changes:` from `ReleaseNotes.kt`, create the annotated `v<version>` tag, compile and upload `ZnepLinkCleaner-v<version>.apk`, `ZnepLinkCleaner.bundle`, `ZnepLinkCleaner-git.zip`, and `ZnepLinkCleaner-v<version>-source.zip` to GitHub Releases, refresh `git_commits.json`, and deploy `https://linkcleaner.znep.com`.

---

## Complete Release Notes & Vibe-Coding Prompt History (`v1.0.0` – `v41.0`)

### `v41.0` (Build 41) — December 22, 2026
**Holo-Prism 3D Breach Cyberpunk Glitchr Overlay: Telemetry-Encoded 3D Request Objects, Dripping Margin Trails, Grand 3D Torus Victories & Zero Steady-State Impact**
- **User Prompt**:
  > *"I'd like an overlay on top of the UX that makes it more cyber punk glitchr style, with a toggle to disable it and clean architecture. It should animate when network operations are being done but not impact steady state. Be creative, consider shaking and shifting, dripping or sliding text trails, and creative rendering of each network request as motion. Successes should be grand. Present some mockups to pick from. / Show me animated versions and add an option includes more 3d effects. / I like Option 4: Holo-Prism 3D Breach, but include more technical details as part of the 3d objects to ensure they have meaning. Ensure the changes don't negatively impact the finished idle display."*
- **Changes**:
  - Added the modular, toggleable **Holo-Prism 3D Breach** Cyberpunk Glitchr Overlay (`ui/glitchr/`) that ignites exclusively during live network operations (shortlink expansion, Amazon product-name lookups, paywall/access probes, archive lookups, gift-link discovery, and syndicated reprint searches) and completely tears down its `withFrameNanos` clock, 3D viewport transforms, and Canvas layer at steady state for guaranteed zero idle impact.
  - Encoded real technical HTTP telemetry into every flying 3D wireframe object via a central non-blocking `NetworkTraceRecorder.liveEvents` stream: 3D geometry maps to operation category (Octahedron = Expand/WebView/Amazon, Cube = Archive, Diamond Prism = Gift, Tetrahedron = Reprint, Hex Scanner = Access), neon palette maps to HTTP status/outcome, 3D scale + nested inner core map to payload bytes (`>= 8 KB`), spin speed & pulsing amber rings map to real latency (`>= 800ms`), `3xx` redirects project forked laser vectors, and each moving object carries a crisp 2-line monospace HUD readout (`METHOD STATUS · HOST` / `LATENCY · BYTES` or `→ REDIRECT TARGET`).
  - Added a receding 3D synthwave perspective depth grid, perspective-scaled dripping vertical margin trails displaying real stripped tracker keys, hosts, MIME types, and HTTP codes, plus bounded spring-damped 3D parallax card tilt and micro-seismic shake impulses that decay to exact `0f` identity on idle.
  - Built a truthful **Grand 3D Success Finale** featuring an expanding, depth-shaded rotating 3D wireframe neon torus shockwave, radially tumbling 3D neon voxel shards scaled to win metrics, and a multi-layer extruded 3D holographic victory banner—strictly gated to verified network wins (never firing on unchanged or failed operations).
  - Added a persistent disable toggle (`enableGlitchrOverlay`, default `true`) accessible both as a `48dp` **`3D:ON` / `3D:OFF`** quick-toggle pill in the Top App Bar and as a switch in **Protection** settings.

### `v40.0` (Build 40) — December 22, 2026
**Interactive Filtered Syndication Candidates: Tap-to-Open Cards, Copy Link Action, Persistent Dialog & Highest-Match Sorting**
- **User Prompt**:
  > *"I want to be able to open filtered syndication candidate links from the detail page. [Selected: Tap card to open plus Copy Link button; Keep dialog open for trying other links; Sort highest headline match first]"*
- **Changes**:
  - Upgraded the **Syndicated Filtered Candidates** dialog from read-only text into interactive, tappable candidate cards displaying outlet, domain, `% MATCH` badge (highlighted for `>= 60%` near-matches), headline, cleaned URL preview, and WCAG-accessible exclusion reason.
  - Tapping any filtered candidate card opens its cleaned, `UrlSecurityValidator`-checked `http://`/`https://` link in the browser while keeping the **Filtered Candidates** dialog open at the current scroll position so users can return and inspect or open additional links.
  - Added a dedicated `48dp` **Copy Link** button on every filtered candidate card wired to `MainViewModel.copyFilteredCandidateLink()` with clipboard toast confirmation and live **`Copied!`** checkmark feedback.
  - Sorted filtered syndication candidates by highest headline match percentage first inside `SyndicatedReprintDiscoveryEngine` (prior to the 15-item cap) and defensively in the dialog UI so strong near-matches always appear at the top above low-similarity noise.

### `v38.0` (Build 38) — December 22, 2026
**Telemetry-Driven Network Hardening: 15s Archive Timeout, Direct `old.reddit.com` HTML, Prose-Aware CAPTCHA Detection, Encrypted Bluesky JWT Cache & Telemetry Accuracy**
- **User Prompt**:
  > *"Analyze this telemetry and recommend changes.  Is there a fixed 8s timeout being set? [Selected: Raise archive readTimeout globally to 15s; Default directly to old.reddit.com HTML mode; Fix all detection and telemetry accuracy bugs; Query canonical URL first in archives, Skip doomed Google News hops for encrypted tokens, Cache encrypted Bluesky JWT across app restarts, Add auth category names and HTTP 401 handling]"*
- **Changes**:
  - Raised `ArchiveLookupEngine` HTTP timeouts from `6s/8s/12s` to `8s` connect / `15s` read / `22s` call so slower archive providers like Ghostarchive (previously hitting 8s timeouts on 10 of 12 lookups) complete reliably while faster concurrent providers still resolve immediately.
  - Switched Reddit gift-link discovery (`GIFT:REDDIT`) to default directly to `old.reddit.com` HTML mode inside the isolated WebView profile for both search and thread comments, eliminating 100% blocked `.json` HTTP `403` requests.
  - Hardened CAPTCHA detection (`ArchiveLookupEngine.isCaptchaPage`) to be strictly HTML-only and editorial-prose-aware—eliminating false `RATE_LIMITED` flags on Perma.cc JSON responses and full publisher/Wayback articles embedding comment/newsletter `g-recaptcha` or `hcaptcha` widgets while preserving detection of genuine Cloudflare interstitials and Archive.today's ~59 KB CAPTCHA gate.
  - Fixed bot-wall title leakage (such as `"Bloomberg - Are you a robot?"`) via substring bot-phrase rejection in `ArchiveShareFormatter.sanitizeTitle()` plus suppressing error-page title/metadata extraction on HTTP `401`/`403`/`429`/`503` responses in `AccessRestrictionDetector`, and added HTTP `401` Access / Bot Block detection.
  - Optimized outbound traffic and telemetry accuracy: all 4 archive providers now query canonical query-stripped URLs first (skipping back-to-back Perma.cc retries after HTTP `429`), encrypted Google News `CBMi...` tokens skip doomed two-hop redirect chases straight to the publisher-domain bridge, DuckDuckGo HTTP `202` responses are tagged and classified as `RATE_LIMITED`, Bluesky session JWTs are encrypted at rest via Android Keystore AES-256-GCM across restarts, and `GIFT:BSKY_AUTH` / `GIFT:REDDIT_AUTH` resolve to friendly display names across Stats and exports.

### `v37.0` (Build 37) — December 22, 2026
**WSJ 6-Character `st=` Gift Token Fix, Unique Article-ID Bluesky Search Tier & Per-Query Scan Trace Telemetry**
- **User Prompt**:
  > *"Authenticated Bluesky lookup did not find a gift link for https://www.wsj.com/tech/ai/googles-ai-powered-answers-are-squeezing-its-cash-cow-ad-business-45cd1bc1 despite it being in https://bsky.app/profile/techmeme.com/post/3n5avqmsgkb2s Why?"*
- **Changes**:
  - Fixed Wall Street Journal and Barron's gift link detection rejecting modern 6-character Base62 `st=` tokens (such as `st=wFYd59` in `@techmeme.com`'s Bluesky post) by updating `GiftPublisherRegistry.detectGiftSignature()` and `isProtectedGiftParam()` to validate 5+ character URL-safe Base62 tokens while still rejecting short flags or generic English words (`st=1`, `st=web`, `st=true`, `st=share`).
  - Improved Bluesky search recall for rewritten and possessive headlines by preferring clean `detectedTitle` words with possessive stripping (`"Google's"` -> `"google"` instead of slug-squashed `"googles"`) in `GiftPublisherRegistry.extractQueryKeywords()` and adding a dedicated `domain_article_id` Bluesky search tier (e.g., `q=45cd1bc1&domain=wsj.com`) for publishers with unique article IDs.
  - Enriched the **Bluesky Gift Scan** HTTP Trace dialog with inline per-request diagnostics (`stage`, `posts`, and `articleHits`) across up to 12 trace lines, and added Robolectric regression tests covering `@techmeme.com`'s exact WSJ `Main Link` facet and `st=wFYd59` preservation.

### `v36.0` (Build 36) — December 21, 2026
**Full Light/Dark WCAG Contrast Audit, Theme-Aware Semantic Tokens & High-Contrast Cyberpunk Section Dividers**
- **User Prompt**:
  > *"This yellow text in the filtered candidates list is unreadable.  Fix and do an audit for similar problems, text should all be accessible medium or high contrast.  Also make ux elements like dividers between result sections more high contrast and cyberpunk and less flat."*
- **Changes**:
  - Fixed unreadable pale-yellow `Reason:` text (`#FDE68A` on white) inside the **Filtered Candidates** dialog, **Expired Gift Links** footer, **Paywalled Snapshots** footer, and `CleanResultCard` telemetry headers by introducing theme-aware `CyberSemanticColors` (`MaterialTheme.cyberColors`) meeting WCAG AA/AAA contrast across both Light and Dark themes.
  - Completed a full Light & Dark mode contrast and accessibility audit across Clean, History, Stats, Protection, and all dialogs: upgraded light-mode accent palette (`#0B665F` primary, `#B44300` secondary replacing `#FB8500`, `#BE185D` tertiary, `#334155` secondary text), fixed dark-on-dark `Copy Gift` button labels in Light Mode, fixed pale-pink Stats reset icons and `outline`-tinted text/chevrons, aligned `onPrimaryContainer`/`onSecondaryContainer` badges, and enforced `48dp` touch targets on secondary interactive controls.
  - Replaced flat gray dividers and section headers with dimensional high-contrast cyberpunk HUD components (`CyberComponents.kt`): dual-track glowing `CyberSectionDivider` signal rails with chamfered terminal caps, telemetry slashes, and bordered HUD chips between result sections; `CyberCompactDivider` inside modals; `CyberSectionHeader` bars with neon anchor stripes and bordered `RE-CHECK` pills; `CyberShellRail` top/bottom chrome horizons; and `cyberCornerBrackets` reticle accents on primary cards.

### `v35.0` (Build 35) — December 21, 2026
**Pixel Tablet Safe-Inset Reddit Login Layout, Chrome User-Agent Sanitization & Resilient HTML Fallback for Reddit 403s**
- **User Prompt**:
  > *"The new version has two issues: 1. The "I'm signed in" button is only partially visible at the bottom of the screen on a pixel tablet. 2. Even after signing in and clicking the button I still get "Reddit session expired or blocked (HTTP 403). Please sign in again."."*
- **Changes**:
  - Fixed `RedditIsolatedLoginDialog` clipping on Pixel Tablet and Android 15/16 edge-to-edge displays by setting `decorFitsSystemWindows = false`, applying `safeDrawingPadding()` + tablet max-width centering (`840dp`), and moving the **I'M SIGNED IN** verify button to a dedicated top action bar above the WebView so it is never obscured by the tablet taskbar or on-screen keyboard.
  - Eliminated false HTTP `403` blocks on signed-in Reddit sessions by stripping Android WebView's `; wv` and `Version/X.X` User-Agent markers consistently across login and background lookup WebViews, replacing the `/robots.txt` anchor with normal `old.reddit.com` navigation, and tagging local sandbox blocks with HTTP `451` + `X-ZLC-Sandbox-Blocked` instead of `403`.
  - Upgraded `RedditIsolatedProfileManager.verifySession()` to detect the signed-in username directly from authenticated `old.reddit.com` and `www.reddit.com` HTML DOM before falling back to `/api/me.json`, with delayed post-login cookie-flush verification.
  - Added automatic `old.reddit.com` HTML search & thread-comment fallback (`parseOldRedditSearchHtml` & `parseOldRedditThreadHtml`) in `GiftLinkDiscoveryEngine.searchReddit` whenever `.json` endpoints return HTTP `403`.

### `v34.0` (Build 34) — December 21, 2026
**Isolated Reddit WebView Multi-Profile Login (`WebViewFeature.MULTI_PROFILE`), Authenticated Headless JSON Gift-Link Discovery & One-Tap Reddit Web Handoff**
- **User Prompt**:
  > *"Reddit looks ups always fail with a 403.  Can this be fixed, without or with authentication, or should reddit be removed? / Can it use a web view or something if I'm logged into the browser? / Use WebViewFeature.MULTI_PROFILE and let me login inside that profile to maintain isolation."*
- **Changes**:
  - Added Jetpack WebKit (`androidx.webkit:webkit:1.18.0`) and built `RedditIsolatedProfileManager` backed by `WebViewFeature.MULTI_PROFILE` & `ProfileStore` using a dedicated named profile (`reddit_gift_session`) strictly isolated from the cookie-free default WebView profile used by `FacebookWebViewExpander`.
  - Added an interactive in-app `RedditIsolatedLoginDialog` bound exclusively to `reddit_gift_session` with strict HTTPS Reddit domain allowlisting, file/content access disabled, SPA/redirect login detection, and automatic `/api/me.json` verification.
  - Upgraded `GiftLinkDiscoveryEngine.searchReddit` to execute `search.json` and up to 3 matching thread comment `.json` fetches inside a tightly sandboxed headless WebView bound to `reddit_gift_session` (using Chromium's native TLS stack and `WebViewCompat.addWebMessageListener` while blocking all non-Reddit subresources and never logging cookies).
  - Eliminated doomed anonymous `403` Reddit requests when signed out (reporting `SIGN IN · PROFILE` with a one-tap inline sign-in prompt and automatic re-scan after login) and added a collapsible **Reddit Isolated Profile (Optional)** card in Protection with Sign In, Verify, and one-tap **Sign Out & Wipe Profile** controls.
  - Added a zero-key **Reddit Web** search handoff chip (`reddit.com/search/?q=...&sort=new`) alongside Bluesky Web, Google Gift Search, and DuckDuckGo.

### `v33.0` (Build 33) — December 21, 2026
**Tiered Structured Bluesky Gift-Link Discovery (URL/Domain Index), Thread Reply & Quoted-Facet Inspection, and Relevance-Ranked Shortener Hardening**
- **User Prompt**:
  > *"I have a failure example on the Bluesky lookup. There is a gift link for https://www.bloomberg.com/news/features/2026-12-21/private-equity-s-zombie-crisis-is-coming-for-cyber-security in https://bsky.app/profile/brendanballou.bsky.social/post/3n56owi2guc24 that isn't found even with an authenticated search. Why and what are the options for fixing? [Selected: Full upgrade: structured API, replies, and token hardening; Not sure / check all cases; accessToken (standard Bloomberg gift param)]"*
- **Changes**:
  - Replaced brittle plain-text Bluesky `q=` queries with a 5-tier early-exit ATProto `searchPosts` waterfall: canonical article URL lookup (hitting Bluesky's URL-normalized link/card index), structured `domain=` + compact high-signal keywords (no rigid `"gift"` word or stop-word requirement), structured `domain=` + `"gift"` sweep, inline `domain:<host>` recent sweep (`limit=100` with timezone-safe publication-date `since=` scoping), and official gift shortener domain fallback (`bloom.bg`, `nyti.ms`, etc.).
  - Added bounded Bluesky thread reply & parent inspection via `app.bsky.feed.getPostThread` (up to 4 top matching discussion threads, `depth=6`, `parentHeight=3`) so gift links shared in author self-replies, commenter replies, or parent posts are automatically discovered.
  - Expanded Bluesky post JSON parsing to extract inline link facets and text inside quoted posts plus nested `app.bsky.embed.recordWithMedia#view` (`embed.record.record`) structures, while preserving active discussion posts for thread inspection.
  - Hardened official gift shortener expansion (raising per-source cap to 8 with deduplication and relevance-prioritized ordering), added `access_token` alongside `accessToken` for Bloomberg while continuing to strip `sref` / `embedded-checkout` trackers, upgraded the `Bluesky Web` handoff link to use `domain:<publisher>`, and surfaced inspected thread counts + 10-line HTTP traces in the scan diagnostic modal.

### `v32.0` (Build 32) — December 20, 2026
**MIT-0 (MIT No Attribution) Open-Source License, AI-Authorship Provenance & ZnepLinkCleaner Brand Reservation Notice**
- **User Prompt**:
  > *"There is no stated license is there? Suggest one, considering the questionable copyright status of AI generated code to start. [Selected: MIT-0 (public-domain style, no attribution, keeps disclaimer); Yes, clarify AI authorship and reserve ZnepLinkCleaner trademarks; GitHub repo, web portal, and in-app screen (v32.0)]"*
- **Changes**:
  - Adopted the OSI-approved **MIT No Attribution (`MIT-0`)** open-source license in an unmodified root [`LICENSE`](LICENSE) file so GitHub automatically detects and badges `MIT-0` while preserving the **AS-IS** warranty and no-liability disclaimer without requiring copyright attribution on AI-generated code.
  - Added a companion [`NOTICE`](NOTICE) document clarifying AI-authorship provenance (`MIT-0` applies to the fullest extent of any copyrightable human direction/edits while asserting no copyright over purely AI-generated output) and reserving the `ZnepLinkCleaner`, `Zlc`, `znep.com`, `linkcleaner.znep.com`, and `com.znep.linkcleaner` brand identifiers.
  - Added a collapsed-by-default **License & Brand Notice (`MIT-0`)** card in the Android app's Protection tab (`LicenseNoticeCard.kt` & `LicenseInfo.kt`) with plain-English AI-authorship and trademark callouts, scrollable verbatim `MIT-0` text, one-tap **Copy License**, **GitHub LICENSE** link, and an About card license indicator.
  - Surfaced the `MIT-0` license badge, dedicated **License, AI-Authorship & Brand Notice** section (with collapsible verbatim license text), and `v32.0` prompt-tracked release history across `README.md`, `CHANGELOG.md`, `download_portal/index.html`, and `download_portal/repo.html`.

### `v31.0` (Build 31) — December 20, 2026
**Syndicated Free Reprint Discovery (All Publishers), Abbreviation-Aware Strict Verification & Persistent Local HTTP Telemetry Stats Tab with JSON/Text Export**
- **User Prompt**:
  > *"The current app can't find non paywalled versions of https://www.seattletimes.com/seattle-news/climate-lab/secret-planning-ahead-of-massive-amazon-data-centers-in-wa-sparks-fury/ I found it syndicated without a paywall at https://www.chronline.com/stories/secret-planning-ahead-of-massive-amazon-data-centers-in-washington-state-sparks-fury,413768 Can we enhance the app to find this, and can it generalize beyond the Seattle Times? [Selected: Direct on-device news feeds and web search (no API keys); Strictly verified syndicated reprints only; Run in parallel with Archives and Gift Links on one tap] / I'd also like to add tracking for all external HTTP requests by category so there are summaries of how often each works and fails stored locally. For example, it should make it clear that the reddit automated lookups are always failing. This should appear on a separate stats page and not clutter the main UI. Also maintain a log over time showing requests and responses, failures, successes that can be exported easily for analysis to improve future versions and remove or enhance lookups that never work."*
- **Changes**:
  - Added general-purpose, zero-API-key **Syndicated Free Reprint Discovery** (`SyndicatedReprintDiscoveryEngine`) running in parallel with Gift Links and Web Archives on one tap across Bing News RSS, Google News RSS (offline Base64 protobuf URL decode + source-domain bridge fallback), and DuckDuckGo HTML — generalizing beyond *The Seattle Times* to any paywalled publisher.
  - Built abbreviation-aware headline fingerprinting & matching (expanding US state abbreviations like `WA` <-> `Washington` and stripping redundant `"state"` tokens, plus extracting authors, publisher name, and lead snippets during existing probes) so copy-edited reprints like Seattle Times -> Chronline match cleanly.
  - Enforced a strict two-stage verification gate requiring live full-article editorial HTML (never paywalled mirrors) plus reprint identity proof (canonical link, headline + byline/origin-publisher/wire-credit/lead-shingle match, or `>=85%` near-verbatim headline match), with a collapsible Rejected Candidates inspector and one-tap **Copy Link / Copy Bundle / Share / Open** actions.
  - Added persistent local SQLite HTTP telemetry (Room `v1 -> v2` non-destructive migration) tracking every outbound request across 17 categories (Expansion, Access Probes, Gift Links, Syndicated Reprints, Web Archives) with an explicit outcome taxonomy distinguishing `OK` (`2xx/3xx`) and `Not Found` (`404`) from `Blocked` (`401/403/451`), `Rate-Limited` (`429/CAPTCHA`), and `Network Errors`.
  - Added a dedicated **Stats** bottom navigation tab (keeping the main Clean screen uncluttered) featuring lifetime per-category reliability bars, a prominent **Consistently Failing Lookups** alert banner (immediately flagging broken endpoints like Reddit automated lookups), a filterable/expandable chronological request & response log (2,000-entry rolling buffer with automatic query-token redaction), and one-tap **Share JSON**, **Save JSON**, **Copy Summary**, and **Reset** controls.

### `v30.0` (Build 30) — December 14, 2026
**Amazon Product Page Allowlist Sanitization (`lv`, `rsd`, `edk`, `social_share`, `channelId`, `plpRedirect`), Seller-Offer Preservation & Readable Product Name URLs**
- **User Prompt**:
  > *"What are the tracking params on this link? https://www.amazon.com/dp/B0B9NNWXVP?lv=shuf&rsd=...&edk=...&social_share=cm_sw_r_apan_dp_KYB0TVEKPC1ZC30V8P5Q&channelId=704&plpRedirect=mhFallback This is post cleaning with the current version of ZLC. Should they be removed? [Selected: Strip all unknown params on Amazon product pages; Preserve seller-offer selectors (smid, m, aod)] / Can we also add support for including the product name in Amazon urls?"*
- **Changes**:
  - Upgraded Amazon product detail pages (`/dp/<ASIN>`, `/gp/product/<ASIN>`, and mobile `/gp/aw/d/<ASIN>`) to strict allowlist query sanitization: strips `lv`, `rsd`, `edk`, `social_share`, `channelId`, `plpRedirect`, and all unknown or future Amazon tracking tokens while keeping non-product Amazon pages (like `/s?k=...` searches) intact.
  - Preserved Amazon seller-offer selectors (`smid`, `m`, `aod`) on Amazon product pages (isolating `smid` from NYT publisher share telemetry so Amazon Seller Merchant IDs stay intact while NYT `smid` trackers are still stripped) and continued honoring the **Keep Amazon affiliate tags** toggle (`tag`, `linkCode`).
  - Added readable Amazon product-name URL support (`/<Product-Name>/dp/<ASIN>`) governed by a new **"Include product name in Amazon URLs"** Protection toggle (enabled by default): preserves and sanitizes existing product slugs offline and performs a tracker-free bounded canonical/title lookup for bare `/dp/<ASIN>` links (skipping network lookups in Offline-Only Mode and rejecting bot/CAPTCHA pages).
  - Cataloged `social_share`, `rsd`, `edk`, `lv`, `channelId`, and `plpRedirect` in `KNOWN_TRACKING_PARAMS` with host-scoped false-positive guards, case-insensitive forensic lookup, and expanded global Amazon regional subdomain matching (`www.amazon.ca`, `www.amazon.fr`, `www.amazon.co.jp`, `www.amazon.com.au`, etc.).
  - Updated `CleanResultCard` with a truthful `PRODUCT NAMED` badge when an already-clean bare `/dp/<ASIN>` URL is enriched with its product name, and updated the `[ Amazon ]` quick-test sample preset.

### `v29.0` (Build 29) — December 6, 2026
**Instagram Media Permalink Sanitization (`knvt` & Rotating 4-Letter Tokens), `threads.com` Support & Expanded Cross-Platform Tracker Rules**
- **User Prompt**:
  > *"Instagram reel links should have the knvt param stripped.  What others are missing too? [Selected: Strip all query params on Instagram media paths except img_index; Meta, Instagram, and threads.com share tokens (knvt, ig_rid, funlid); TikTok, YouTube, and Spotify share params (is_copy_url, ab_channel, pt, pi); Ad click IDs and marketing trackers (Pinterest epik, Snapchat sccid, Taboola, Klaviyo, Yahoo); Google Search copy-link telemetry (ved, ei, sxsrf, sca_esv, uact)]"*
- **Changes**:
  - Added path-aware Instagram media permalink sanitization (`/reel/`, `/reels/`, `/p/`, `/tv/`) that strips all query parameters except `img_index` (preserving multi-photo carousel slide deep-links while automatically defeating `knvt` and any future 4-letter rotating Meta telemetry keys).
  - Added `knvt`, `ig_rid`, `ig_mid`, `ig_web_copy_link`, `ig_web_button_share_sheet`, `funlid`, and `source_surface` to `KNOWN_TRACKING_PARAMS` and Instagram host rules, plus `threads.com` domain parity alongside `threads.net`.
  - Expanded TikTok, YouTube, and Spotify share parameter coverage (`is_copy_url`, `enter_from`, `enter_method`, `social_share_type`, `share_author_id`, `sec_user_id`, `timestamp`, `user_id`, `ab_channel`, `attr_tag`, `pt`, `pi`, `dl_branch`).
  - Added Google Search copy-link telemetry parameters (`ved`, `ei`, `sxsrf`, `sca_esv`, `uact`, `gws_rd`) and major ad click-ID / marketing trackers (Pinterest `epik`, Snapchat `sccid`, Nextdoor `ndclid`, Taboola `tblci`, Outbrain `dicbo` & `obOrigUrl`, Klaviyo `_kx` & `_ke`, and Yahoo `guccounter`, `guce_referrer` & `guce_referrer_sig`).
  - Introduced `HOST_SCOPED_ONLY_PARAMS` guard for short generic parameter names (`pt`, `pi`, `ved`, `ei`, `uact`, `timestamp`, `user_id`) so they are documented in the Rule Dictionary and stripped on their target platforms without risking false positives on arbitrary domains.

### `v28.0` (Build 28) — December 1, 2026
**Shared Gift Link Discovery (Bluesky, Hacker News & Reddit), Live Unlocked Verification, Encrypted Optional Bluesky App Password & Gift-Token Cleaner Protection**
- **User Prompt**:
  > *"Is it practical to add a feature that searches for people sharing gift links to articles on sites that support that?  Possible sources are social media sites including Bluesky and general web search. [Selected: Social APIs (Bluesky, HN, Reddit) + web search links; Public API + optional App Password + web fallback; Integrated into the existing Paywall / Archive panel; Yes, verify unlocked HTML and clean non-gift trackers]"*
- **Changes**:
  - Added a centralized `GiftPublisherRegistry` covering 25 major gift-supporting publications (NYT, The Athletic, Washington Post, WSJ, Barron's, The Atlantic, Bloomberg, Financial Times, The Economist, The New Yorker, WIRED, Vanity Fair, Boston Globe, LA Times, SF Chronicle, Seattle Times, Globe and Mail, Toronto Star, The Times, Telegraph, HBR, MIT Tech Review, STAT News, The Information).
  - Protected all publisher gift-unlock parameters (`unlocked_article_code`, `pwapi_token`, `st`, `gift`, `accessToken`, `shareToken`, `gift_token`, `shareType=gift`) inside `LinkCleaner` even in Strict Mode while stripping social/referral trackers (`smid`, `reflink`, `sref`, `mbid`, `wpisrc`, `utm_*`) and recognizing already-gifted URLs.
  - Implemented concurrent `GiftLinkDiscoveryEngine` searching Bluesky (`facets`, external embeds, quoted posts), Hacker News (Algolia stories & comments), and Reddit (public search + thread comments) with strict exact-article canonical path matching and safe official gift shortener expansion (`nyti.ms`, `wapo.st`, `on.ft.com`).
  - Added bounded Stage 2 live HTML verification distinguishing **`[ VERIFIED UNLOCKED ]`** gift links from **`[ GIFT · UNVERIFIED ]`** bot-gated links and demoting **`[ ✕ EXPIRED / LOCKED ]`** gift tokens to a muted footer.
  - Integrated **Shared Gift Links** directly above the 4 trust-ranked archives inside the Paywall & Archive panel with one-tap **Copy Gift**, **Copy Bundle**, **Share**, **Open**, **Source Post**, per-source scan diagnostics, and zero-key one-tap browser search chips (**Bluesky Web**, **Google**, **DuckDuckGo**).
  - Added optional on-device Android Keystore (`AES-256-GCM`) encrypted **Bluesky Handle & App Password** settings in Protection so users can reliably authenticate Bluesky searches whenever the public API returns HTTP `403`, with zero credential logging in network traces.

### `v27.0` (Build 27) — November 29, 2026
**Archive.today NYT Query Param & Multi-Hop Fix, Clickable Per-Archive Check Details Inspector & Hidden Condensed Network Trace Export**
- **User Prompt**:
  > *"This irl https://www.nytimes.com/2026/11/29/world/africa/trump-south-africa-refugees.html?smtyp=cur was available on archive.today but didn't show as available. Maybe the query param? Also, there should be a specific status show for each archive site that is a link to showing the details of the check. That would make debugging easier. Also a way to export a condenser text trace of all network requests and responses hidden away somewhere."*
- **Changes**:
  - Fixed Archive.today availability misses on NYT and query-tagged links by adding `smtyp`, `smprod`, `emc`, `campaign_id`, `instance_id`, `segment_id`, and `regi_id` to `LinkCleaner` (plus `nytimes.com` host-scoped share telemetry stripping while preserving `unlocked_article_code` gift links).
  - Added automatic canonical query-stripped fallback retries across all 4 archive providers (Wayback Machine, Perma.cc, Archive.today, Ghostarchive) whenever an exact URL lookup misses, while preserving content-identifying query keys like `?v=` or `?id=`.
  - Fixed Archive.today multi-hop cross-mirror redirects (`archive.today` -> `archive.ph` -> snapshot ID), raised Stage 2 HTML read cap from 128 KB to 512 KB to clear Archive.today's large inline CSS head, and relaxed soft NYT `gateway-content` DOM markers when full editorial prose is present.
  - Displayed a specific clickable status link on every archive provider row (including Available, Paywalled, and Not Archived rows) that opens a dedicated **Check Details Inspector** dialog with HTTP status, latency, bytes read, editorial paragraph/word counts, detected flags, and per-provider HTTP trace steps.
  - Added an ephemeral in-memory `NetworkTraceRecorder` ring buffer (last 200 requests across Expand, Access, Archive, and WebView) with a hidden, collapsed-by-default **Diagnostics & Network Trace** export panel tucked into the Protection tab (Copy, Share, Save `.txt` via zero-permission SAF, and Clear).

### `v26.0` (Build 26) — November 29, 2026
**Zero-Token GitHub Actions Release & Pages Pipeline, Local Server Retirement & Versioned APK Downloads (v26.0 / Build 26)**
- **User Prompt**:
  > *"Let's do the zero token GitHub actions plan for now. / Now bump the app version so I can ensure it works end to end."*
- **Changes**:
  - Incremented `versionCode` from `25` to `26` and `versionName` to `"26.0"` to validate the zero-token GitHub Actions release and GitHub Pages pipeline end to end.
  - Replaced the local container HTTP server (`server.py`) and Gradle `preBuild` daemon hook with unified `.github/workflows/release-and-pages.yml` powered by GitHub's built-in `GITHUB_TOKEN`.
  - Automated `v<version>` annotated tag creation, signed debug APK compilation, GitHub Releases asset publishing (`ZnepLinkCleaner-v<version>.apk`, `ZnepLinkCleaner.apk`, `ZnepLinkCleaner.bundle`, `ZnepLinkCleaner-git.zip`, and `ZnepLinkCleaner-v<version>-source.zip`), and live Commit Explorer regeneration on `https://linkcleaner.znep.com`.
  - Commented out `GITHUB_TOKEN` in `.env.example` so the Android app declares zero active runtime secrets and APK sharing stays unrestricted, while linking the portal APK button directly to versioned `ZnepLinkCleaner-v26.0.apk` downloads.

### `v25.0` (Build 25) — November 24, 2026
**Hardened Archive Paywall Validation (`ft.com` Wayback Fix), Collapsible Compact Input Bar & Unified Above-the-Fold Clean + Paywall Card**
- **User Prompt**:
  > *"Two issues found. 1. It shows ft.com links as accessible as the full article on web.archive.org even when it is still paywalled there. 2. The ux needs tweaking so it is clear a link is paywalled above the fold on a phone. It still needs cleaning before de-paywalling but there is too much clutter especially if it is already clean and just paywalled. This may require integrating the UX of the two functions more. [Selected: Collapse input to compact bar with Edit/Clear; Single unified card with compact actions and inline archives; Demote to muted footer labeled Paywalled Snapshot]"*
- **Changes**:
  - Fixed false-positive `VERIFIED FULL ARTICLE` results on Financial Times (`ft.com`) and similar Wayback Machine snapshots by stripping structural chrome (`<nav>`, `<header>`, `<footer>`, `<aside>`, `<form>`) before counting words, detecting hard paywall barriers (`o-barrier`, `barrier-grid`, pricing tables, JSON-LD `isAccessibleForFree=false`), and requiring genuine multi-paragraph `<p>` editorial prose (`>= 4` non-boilerplate paragraphs, `>= 250` editorial words).
  - Added automatic fallback probing of an earlier distinct-digest Wayback CDX capture whenever the newest Wayback snapshot turns out to be a paywalled barrier page.
  - Demoted confirmed paywalled snapshots out of primary actionable archive cards into a dedicated muted footer explicitly labeled **`[ ✕ PAYWALLED SNAPSHOT ]`** with a subtle `Inspect ↗` link.
  - Auto-collapsed the URL input console into a compact 1-line bar (~52dp) with **Edit** and **Clear** buttons once a link is processed so clean status, paywall badge, actions, and archive lookup sit cleanly above the fold on phones.
  - Unified link-cleaning and paywall/archive recovery into a single integrated card (`CleanResultCard` + `InlineArchiveRecoveryContent`) with side-by-side status pills (`[ ✓ ALREADY CLEAN ]` / `[ CLEANED -XX% ]` + `[ PAYWALLED ]` / `[ REGION LOCKED ]`), a compact single-row `Copy | Share | Open` action strip, and inline archive search without redundant already-clean filler.

### `v24.0` (Build 24) — November 24, 2026
**Hybrid Paywall & Region-Lock Detection, Trust-Ordered Archival Link Lookup, Two-Stage Full-Article Validation & Smart Clipboard Bundling**
- **User Prompt**:
  > *"I want to explore adding the ability to find archived links that bypass paywalls. If a link is detected as paywalled or otherwise blocked, there should be a new ux section that offers archival links. Propose methods for (1) determining if a link is paywalled or region locked and the (2) determining what archival sites have the full article and displaying them on order of trust with an indicator of if they are validated. This capability is orthogonal to cleaning links but can fit nicely into the same UX flow. [Selected: Hybrid known-domain list + live HTTP/HTML check; Auto-detect paywall, tap to search archives; Two-stage API check + full-text heuristic; Curated archives (Wayback, Perma.cc, Archive.today, Ghostarchive)] / When copied to the clipboard, include the original paywalled link and the archival link, indicating it is paywalled. Include the title as well if it isn't represented in the URL."*
- **Changes**:
  - Added Hybrid Paywall & Region-Lock Detection (`AccessRestrictionDetector`) combining an instant offline registry of 50 known hard/metered publishers with a bounded SSRF-safe live HTTP/HTML probe (`HTTP 402`/`451`/`403`, subscribe/login redirects, Schema.org JSON-LD `isAccessibleForFree=false`, paywall vendor scripts, and geo-block copy) while honoring Offline-Only Mode.
  - Added an orthogonal **Archive Recovery** section (`ArchiveRecoverySection`) inside `CleanScreen` that auto-reveals on paywalled/region-locked links (plus a compact manual `[+] Check Web Archives` trigger on unflagged links) and keeps all third-party archive queries strictly user-initiated.
  - Implemented concurrent Two-Stage Archival Discovery & Validation (`ArchiveLookupEngine`) across 4 trust-ordered providers: `#1 Wayback Machine`, `#2 Perma.cc`, `#3 Archive.today` (with honest CAPTCHA/unvalidated fallback), and `#4 Ghostarchive`.
  - Added truthful validation badges (`[ ✓ VERIFIED FULL ARTICLE ]`, `[ ◐ PARTIAL / PAYWALLED ]`, `[ ◐ SNAPSHOT · UNVERIFIED ]`, `[ ◇ UNVALIDATED · DIRECT LOOKUP ]`, and compact `[ ✕ NOT ARCHIVED ]` footer) using bounded 128 KB readable word-count & paywall-marker heuristics.
  - Implemented smart Archive Clipboard & Share Bundling (`ArchiveShareFormatter`): copies/shares both the labeled original link (`Original (Paywalled): ...`) and archival link (`Archive (...): ...`), automatically prepending the extracted article title whenever it is not already represented in the URL path slug.

### `v23.0` (Build 23) — November 23, 2026
**Reddit Opaque Share Link (`/r/<sub>/s/<id>` & `/u/<user>/s/<id>`) Expansion, Readable Title Permalink Resolution & Deep-Link Tracker Purge**
- **User Prompt**:
  > *"I tried to expand a Reddit link from the https://www.reddit.com/r/Seattle/s/XXXXXXXXXX form to a readable untracked link with the reddit and title included. [Selected: Expand both /r/<sub>/s/<id> and /u/<user>/s/<id> share links; Comment threads: Keep readable path + comment ID, strip all tracking params]"*
- **Changes**:
  - Added automatic HTTP redirect & canonical permalink expansion for Reddit opaque share links (`reddit.com/r/<subreddit>/s/<id>`, `reddit.com/u/<user>/s/<id>`, and `reddit.com/user/<user>/s/<id>`) into human-readable `https://www.reddit.com/r/<subreddit>/comments/<postId>/<post_title_slug>/` URLs.
  - Preserved full comment thread context paths (`/r/<subreddit>/comments/<postId>/<title_slug>/<commentId>/`) when expanding Reddit comment share links while stripping all tracking query parameters.
  - Expanded Reddit telemetry & Branch.io deep-link tracker dictionary to purge `$deep_link`, `%24deep_link`, `correlation_id`, `ref`, `ref_campaign`, `ref_source`, `_branch_match_id`, `_branch_referrer`, `rdt_cid`, `post_fullname`, and `chainedPosts` alongside `share_id`, `shrid`, and `rdt`.
  - Added HTML `canonical`/`og:url`/`meta-refresh` fallback resolution in `UrlExpander` when Reddit serves a 200 HTML redirect response, plus bounded network expansion for in-place `ACTION_PROCESS_TEXT` (`'Zlc'`) replacements and a `[ Reddit ]` test chip.

### `v22.0` (Build 22) — November 3, 2026
**Compact `'Zlc'` Text Selection Toolbar Action, `text/*` MIME Expansion, HTTP/HTTPS Smart Selection Link Handler & Partial `'https'` Selection Guard**
- **User Prompt**:
  > *"What are some example apps that support in place link cleaning? I tried one but it only sent the https part not the whole URL. Can I make zlc show up more often in the various menus that show up after selecting text? [Selected: Broaden PROCESS_TEXT to all text MIME types, Add HTTP/HTTPS link handler for Smart Selection; Label: Zlc; Partial selection: Show a helpful Toast and leave text unchanged]"*
- **Changes**:
  - Added a dedicated `ProcessTextAlias` with the ultra-compact **`Zlc`** label and `android:priority="100"` so Android's floating text selection toolbar fits it on the primary bar instead of pushing 15-character `"ZnepLinkCleaner"` into the `⋮` overflow menu.
  - Broadened `ACTION_PROCESS_TEXT` intent filters from `text/plain` to all `text/*` MIME types (supporting rich-text editors, HTML/Markdown inputs, and custom text views).
  - Added an exported HTTP/HTTPS `CATEGORY_BROWSABLE` `LinkHandlerAlias` (`"Zlc Clean"`) so Android's `TextClassifier` Smart Selection and link menus can route highlighted URLs directly to ZnepLinkCleaner.
  - Implemented a Partial URL Selection Guard (`LinkCleaner.isPartialUrlSelection`) for `ACTION_PROCESS_TEXT`: when double-tapping a URL in an input box only highlights `"https"` (due to Android stopping word selection at `://`), `Zlc` shows a helpful Toast and returns `RESULT_CANCELED` so the user's text remains untouched without hijacking the screen.

### `v21.0` (Build 21) — November 3, 2026
**Google Play Publishing Version Bump (v21.0 / Build 21)**
- **User Prompt**:
  > *"Publishing to Google Play finished. Please bump the version code: increment `versionCode` by 1 in the app build.gradle(.kts) file, and set `versionName` to \"<new versionCode>.0\"."*
- **Changes**:
  - Incremented `versionCode` from `20` to `21` and updated `versionName` to `"21.0"` following Google Play publishing completion for `v20.0`.
  - Synchronized `v21.0` release notes and triggering prompt across the Android app (`ReleaseNotes.kt`), linked GitHub repository (`README.md` & `CHANGELOG.md`), and web portal (`index.html` & `repo.html`).
  - Committed `v21.0` as a separate prompt-annotated commit on `main`, tagged `v21.0`, and pushed to `https://github.com/znep/znep-link-cleaner` (`main`, `gh-pages`, and GitHub Releases).

### `v20.0` (Build 20) — November 3, 2026
**Facebook Native Deep-Link (`fb://native_post`) Base64 Permalink Decoder, `wtsid` Tracker Purge & GitHub Pages/Releases Hosting**
- **User Prompt**:
  > *"Does it make sense to setup the git repository so I can host the website on GitHub pages? Or something? Explain each option presented. / This happened trying to expand a Facebook link from a copy from a text field."*
- **Changes**:
  - Decoded Facebook native Android app deep-link redirects (`fb://native_post/<base64>?wtsid=...`, `fb://facewebmodal/f?href=...`, `fb://story/...`, and `intent://...#Intent;scheme=fb;...`) directly into canonical `https://www.facebook.com/<actorId>/posts/<postId>` permalinks by unpacking Facebook's Base64 GraphQL `S:_I<actorId>:<postId>` token.
  - Eliminated false-positive `"Security Firewall // Unsafe Redirect Blocked"` errors when Facebook mobile web pages attempt to launch the native `fb://` app scheme during headless WebView expansion.
  - Added DOM meta-tag fallback extraction (`al:android:url`, `link[rel=canonical]`, `og:url`) in `FacebookWebViewExpander` and added `wtsid`, `_rdc`, and `_rdr` to `KNOWN_TRACKING_PARAMS`.
  - Deduplicated stacked security advisory banners and clarified the output URL box header when warnings are present in `CleanResultCard`.
  - Configured GitHub Pages static deployment (`gh-pages` + `CNAME` `linkcleaner.znep.com`) and automated GitHub Releases binary asset publishing via the GitHub REST API.

### `v19.0` (Build 19) — November 2, 2026
**Google Play Publishing Version Bump (v19.0 / Build 19)**
- **User Prompt**:
  > *"Publishing to Google Play finished. Please bump the version code: increment `versionCode` by 1 in the app build.gradle(.kts) file, and set `versionName` to \"<new versionCode>.0\"."*
- **Changes**:
  - Incremented `versionCode` from `18` to `19` and updated `versionName` to `"19.0"` following Google Play publishing completion for `v18.0`.
  - Synchronized `v19.0` release notes and triggering prompt across the Android app (`ReleaseNotes.kt`), linked GitHub repository (`README.md` & `CHANGELOG.md`), and web portal (`index.html` & `repo.html`).
  - Committed `v19.0` as a separate prompt-annotated commit on `main`, tagged `v19.0`, and pushed to `https://github.com/znep/znep-link-cleaner`.

### `v18.0` (Build 18) — November 2, 2026
**Unchanged Link Indicator, Randomized Cyberpunk 'Z' Glitch Engine, In-Place Text Replacement, Canonical AMP/Amazon Simplifier & Redirect Hop Trace**
- **User Prompt**:
  > *"Give me some ideas for useful features to add that are technically solid. This could include ux changes, but the less ux bloat the better. / Additionally, indicate clearly if the link is unchanged instead of requiring the user to compare the two versions of it. / Also make the Z jiggle more or do other cool visual things randomly."*
- **Changes**:
  - Added an unmistakable **`[ ✓ UNCHANGED // ALREADY CLEAN ]`** emerald status badge, `0 B CHANGED` pill, and `"VERIFIED CLEAN LINK // IDENTICAL TO INPUT"` notice on `CleanResultCard` so users never have to visually diff two identical URLs.
  - Upgraded the `Zlc` logo with a **5-mode Randomized Cyberpunk `Z` Glitch & Stunt Engine** (Seismic Tri-Chromatic Jiggle, Horizontal CRT Scanline Slice Tear, Kinetic Snap-Flip, High-Voltage Neon Overdrive with corner sparks, and Quantum Blink) in both the Android UI (`ZlcLogo.kt`) and web portal (`index.html`, `repo.html`).
  - Added zero-UI **In-Place Android Text Selection Replacement (`ACTION_PROCESS_TEXT` write-back)**: highlighting a dirty URL inside any editable text field (Signal, WhatsApp, Gmail, Notes) and tapping **ZnepLinkCleaner** replaces the link in-place without switching apps.
  - Added **Canonical URL Normalization**: unwraps Google AMP cache/viewer URLs (`*.cdn.ampproject.org/v/s/...` and `/amp` suffixes) and condenses verbose Amazon product paths (`/Product-Title-Slug/dp/ASIN/ref=...`) down to canonical `/dp/<ASIN>` permalinks.
  - Added a collapsible **Redirect Hop Chain Inspector** that records every intermediate redirect hop (`Offline Shim`, `AMP Cache Unwrap`, `HTTP 301`/`302`, `Meta WebView`) and displays the step-by-step trace on demand.

### `v17.0` (Build 17) — November 2, 2026
**Google Play Publishing Version Bump (v17.0 / Build 17) & Tagged GitHub Release Sync**
- **User Prompt**:
  > *"Publishing to Google Play finished. Please bump the version code: increment `versionCode` by 1 in the app build.gradle(.kts) file, and set `versionName` to \"<new versionCode>.0\"."*
- **Changes**:
  - Incremented `versionCode` from `16` to `17` and updated `versionName` to `"17.0"` following Google Play publishing.
  - Synchronized `v17.0` release notes and triggering prompt across the Android app (`ReleaseNotes.kt`), linked GitHub repository (`README.md` & `CHANGELOG.md`), and web portal (`index.html` & `repo.html`).
  - Committed `v17.0` as a separate prompt-annotated commit on `main`, tagged `v17.0`, and pushed to `https://github.com/znep/znep-link-cleaner`.

### `v16.0` (Build 16) — November 2, 2026
**Untrusted Link Security Hardening, SSRF Firewall, WebView Sandbox & Anti-Phishing Advisories**
- **User Prompt**:
  > *"Analyze the app for security concerns including, but not limited to, dangers of processing untrusted links. Recommend improvements. [Selected: Block private IPs and non-HTTPS schemes in UrlExpander; Lock down Facebook WebView domains, cookies, and file access; Detect homograph, user@host, HTTP, and APK phishing risks; Expand automatically by default with a toggle for Offline-Only mode]"*
- **Changes**:
  - Implemented `UrlSecurityValidator` and `SafePublicDns` in `UrlExpander` to block SSRF redirects against loopback, RFC1918 LAN, link-local, CGNAT, and cloud metadata IPs (`127.0.0.0/8`, `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `169.254.169.254`, IPv6 `::1`/`fe80::`).
  - Enforced strict `http`/`https` scheme validation across all redirect hops, offline link shims, and browser intent launches (blocking `javascript:`, `intent:`, `file:`, `content:`, and `data:` URI injection).
  - Hardened `FacebookWebViewExpander` sandbox: locked navigation and subresource requests strictly to HTTPS official Meta domains, disabled file/content/DOM storage and cookies, and wiped cache/storage on teardown.
  - Added anti-phishing & homograph detection that strips deceptive `user:pass@host` credentials and alerts on Punycode (`xn--`) lookalike domains, `.apk`/`.exe` downloads, raw IPs, and cleartext HTTP links.
  - Added **Offline-Only Mode** toggle in Protection settings to prevent automatic outbound network requests on untrusted shortlinks, with an on-demand **"Expand Shortlink Now"** button.

### `v15.0` (Build 15) — November 2, 2026
**Public GitHub Repo Integration, Live Embedded Commit Explorer & Per-Release Prompt-Annotated Git Commits**
- **User Prompt**:
  > *"I had to manually push changes to GitHub from the UI and it didn't include the prompt in the commit message as requested. I want every new version published to the website to also be pushed to GitHub as a separate commit. Also note the GitHub repo is public and should be linked to and embedded if possible."*
- **Changes**:
  - Linked and embedded the public GitHub repository (`https://github.com/znep/znep-link-cleaner`) across the web portal (`index.html` & `repo.html`) and Android app UI (`CleanScreen.kt` & `RulesScreen.kt`).
  - Added a live interactive **GitHub Repository & Commit Explorer** widget on `linkcleaner.znep.com` that streams real-time commit metadata from GitHub's API and displays expandable prompt-annotated commit messages for all releases (`v1.0.0` – `v15.0`).
  - Rebuilt and standardized all release Git commits (`v1.0.0` through `v15.0`) as separate commits on `main` whose commit message bodies explicitly include the triggering `User Prompt:` and `Changes:`.
  - Added automated GitHub remote push daemon (`scripts/sync_github.py` + `server.py` `.env` watcher) so every new version published to the website is pushed as a separate prompt-annotated commit to `https://github.com/znep/znep-link-cleaner`.

### `v14.0` (Build 14) — November 2, 2026
**Google Play Publishing Version Bump (v14.0 / Build 14)**
- **User Prompt**:
  > *"Publishing to Google Play finished. Please bump the version code: increment `versionCode` by 1 in the app build.gradle(.kts) file, and set `versionName` to \"<new versionCode>.0\"."*
- **Changes**:
  - Incremented `versionCode` from `13` to `14` and updated `versionName` to `"14.0"` following Google Play publishing.
  - Synchronized `v14.0` release notes and triggering prompt across the Android app (`ReleaseNotes.kt`), linked GitHub repository (`README.md` & `CHANGELOG.md`), and web portal (`index.html` & `repo.html`).
  - Repackaged `ZnepLinkCleaner.apk` (`v14.0`), `ZnepLinkCleaner.bundle`, `ZnepLinkCleaner-git.zip`, and `ZnepLinkCleaner-v14.0-source.zip`.

### `v13.0` (Build 13) — November 2, 2026
**Cyberpunk Quivering 'Zlc' Logo & Linked GitHub / Portal Repository Sync**
- **User Prompt**:
  > *"Update the app logo to be a large Z with a smaller \"lc\". Where possible make the Z quiver slightly. It should be cyberpunk inspired but not too complicated. / Also ensure the GitHub repo published is a copy of the linked GitHub repo and the linked GitHub is updated with the prompts and changes for each release. Persist this request."*
- **Changes**:
  - Redesigned app logo to a cyberpunk `Zlc` monogram (large Electric Cyan `Z` with Neon Purple chromatic glitch + smaller steady `lc`).
  - Added interactive & periodic quiver animation to the `Z` in the Android Compose UI (quivers on tap, on link clean/expand, and in periodic bursts) and on the web portal.
  - Updated Android adaptive launcher icons (`ic_launcher_foreground.xml` / `ic_launcher_background.xml`) and all 5 density PNG mipmaps (`mdpi`–`xxxhdpi`).
  - Synchronized the workspace Git repository (`README.md`, `CHANGELOG.md`, annotated Git tags) with the published web portal repo (`repo.html`, `ZnepLinkCleaner.bundle`, `ZnepLinkCleaner-git.zip`).
  - Persisted standing rule in `AGENTS.md`, `README.md`, and unit tests requiring every release's prompt and changes to be synced across the linked GitHub repo and the published portal repo.

### `v12.0` (Build 12) — November 2, 2026
**Google Play Publishing Version Bump, Direct Nginx Portal Hardening & Cloudflare Reverse-Proxy Support**
- **User Prompt**:
  > *"The website is down again. / Publishing to Google Play finished. Please bump the version code: increment `versionCode` by 1 in the app build.gradle(.kts) file, and set `versionName` to \"<new versionCode>.0\". / Remove the dns setup instructions from the website, they are only for me not the public. Also, the option A cloud flare setup is redirecting me to the run.app name not proxying. Note I'm on a free cloud flare plan."*
- **Changes**:
  - Bumped `versionCode` to `12` and `versionName` to `"12.0"` following Google Play publishing.
  - Removed internal DNS setup instructions from the public web portal.
  - Configured Nginx with `absolute_redirect off` and `server_name_in_redirect off` so proxied requests via `linkcleaner.znep.com` never redirect to the underlying container hostname.
  - Hardened public web portal by configuring Nginx (PID 5) to serve `/app/applet/download_portal` directly with zero upstream dependency + self-healing `server.py` daemon.

### `v2.0.0` (Build 11) — November 2, 2026
**ZnepLinkCleaner Rebrand, znep.com Domain & Prompt-Tracked PoC**
- **User Prompt**:
  > *"Before we go further, I want to rename the app. The name should still indicate what it does but be unique in a way that might be legally protectable in the future. Perhaps include \"znep\"... Choose ZnepLinkCleaner. I own znep.com. The app can live under that name, and you can give me DNS entries to setup make linkcleaner.znep.com resolve to the website. Don't worry about backwards compatibility. Ensure you are recording prompts as part of the release notes and have clear messaging the app is a vibe coded proof of concept, and that this instruction sticks in the future."*
- **Changes**:
  - Full rebrand to `ZnepLinkCleaner` across Android UI, system Share Sheet targets, and web portal.
  - Migrated Android `applicationId` to authoritative domain package `com.znep.linkcleaner`.
  - Added prominent "Vibe-Coded Proof of Concept" banner and messaging in-app and on `linkcleaner.znep.com`.
  - Added verbatim/reconstructed User Prompts to every release note entry (`v1.0.0` – `v2.0.0`).
  - Removed legacy `CleanLink` artifacts for a clean break under the `ZnepLinkCleaner` brand.

### `v1.9.0` (Build 10) — November 2, 2026
**Instagram exln Stripping & Enhanced Multi-Platform Tracking Purge**
- **User Prompt**:
  > *"Instagram links still have an exln param that looks like tracking. Should it be removed? If so, update the app and also look for other missing tracking params."*
- **Changes**:
  - Stripped Instagram `exln`, `obrf`, `vrfl`, `srtk`, `cplk`, `dlrf`, and `mdxt` user share tracking tokens.
  - Added Meta Threads `xmt` cross-app telemetry and `slof` share log parameter removal.
  - Purged Reddit user share identity tracking token `shrid`.
  - Added TikTok user profile tracking (`u_code`), preview session (`preview_pb`), and ad click (`ttclid`) removal.
  - Added LinkedIn first-party ad tracking (`li_fat_id`), page instance (`lipi`), and click identifier (`licu`) stripping.
  - Added e-commerce & affiliate parameter coverage for eBay (`mkevt`, `mkcid`, `campid`), AliExpress (`spm`, `scm`), and Impact/Awin.

### `v1.8.0` (Build 9) — November 2, 2026
**Share Sheet Prominence, Public Portal Watchdog & Full Release History**
- **User Prompt**:
  > *"The website is no longer public, ensure it remains public and analyze why previous attempts reverted. Always include the full release notes history on the webpage and within the app somewhere. You don't need to include prompts that don't modify the app itself. In addition, provide tips on how to make the app show up earlier and more prominently in the share dialogue. Modify the app if possible to help."*
- **Changes**:
  - Direct Share Target Shortcut (`shortcuts.xml`) for prioritized top-row Android share sheet placement.
  - High-priority intent filter configuration (`android:priority=100`) for text and URLs.
  - Full Release Notes History viewer accessible directly in app and web portal.
  - Interactive Share Sheet Prominence Guide with 1-tap practice pinning tool.
  - Permanent Nginx auth-bypass watchdog in `server.py` to keep the web portal public 24/7.

### `v1.7.0` (Build 8) — November 2, 2026
**Facebook Headless WebView Expander & Dual-Tier Warning System**
- **User Prompt**:
  > *"Add Option 1 (on-device headless Android WebView resolution) for Facebook share links (/share/p/, /share/r/, etc.) to resolve client-side JS redirects to canonical permalinks. Implement a red warning when Facebook share links fail to expand and an orange advisory for unexpanded shorteners. Include technical details for Facebook share links in the app without cluttering the main screen, and provide a config setting to disable Option 1 (enabled by default)."*
- **Changes**:
  - On-device headless Android WebView expander (Option 1) for Facebook `/share/p/` & `/share/r/` links.
  - Red Warning alert when Facebook permalinks cannot be resolved (private/login gate).
  - Orange Advisory alert for unexpanded opaque shorteners (`bit.ly`, `t.co`, `vt.tiktok.com`).
  - Protection setting to toggle Facebook WebView expansion (enabled by default).
  - Facebook Share Links Architecture technical deep dive in Rules tab.

### `v1.6.0` (Build 7) — November 1, 2026
**Architecture Documentation & Web Portal Infrastructure**
- **User Prompt**:
  > *"Create a public download portal webpage hosting the signed APK, an offline Git bundle, a source archive, an interactive Git repository browser, and a visual system architecture diagram."*
- **Changes**:
  - Architectural topology diagram generation and offline vector assets.
  - Standalone interactive Git Repository Browser (`repo.html`).
  - Web Download Portal with direct APK and Git bundle downloads.

### `v1.5.0` (Build 6) — October 30, 2026
**Retro Monospace Aesthetics & System Share Flow**
- **User Prompt**:
  > *"Restyle the UI with a sleek retro/cyberpunk monospace terminal aesthetic, add auto-copy on share and auto-close after reshare options, and design a custom adaptive launcher icon."*
- **Changes**:
  - Cyberpunk/retro monospace typography and neon telemetry highlights.
  - Auto-copy clean URL to clipboard immediately upon sharing from external apps.
  - Auto-close app after resharing via system sheet to return seamlessly to previous app.
  - Custom adaptive launcher icon with laser-clean vector branding.

### `v1.4.0` (Build 5) — October 28, 2026
**Strict Cleaning Mode & Amazon Affiliate Preservation**
- **User Prompt**:
  > *"Add a Protection / Rules tab with a toggle to preserve Amazon creator affiliate tags while stripping tracking parameters, plus a Strict Cleaning Mode for aggressive heuristic token removal."*
- **Changes**:
  - Strict mode to purge non-standard tokens, unknown query arguments, and custom tracking hashes.
  - Option to preserve Amazon creator affiliate tags (`tag=...`) while purging all tracking telemetry.
  - Protection / Rules tab with granular user preference switches.

### `v1.3.0` (Build 4) — October 26, 2026
**Room SQLite Local History & Privacy Telemetry**
- **User Prompt**:
  > *"Add a local Room database to record cleaned link history on-device and show privacy stats (links cleaned, trackers removed, and bytes saved)."*
- **Changes**:
  - Persistent cleaning history saved securely on-device using Room SQLite.
  - Analytics dashboard: total links cleaned, stripped parameters count, and estimated bytes saved.
  - Individual history item deletion and one-tap history wipe.

### `v1.2.0` (Build 3) — October 24, 2026
**Shortener Traversal & Redirect Engine**
- **User Prompt**:
  > *"Support expanding shortened links like TikTok (vt.tiktok.com), Amazon (a.co, amzn.to), bit.ly, and t.co by following HTTP redirects before cleaning the destination URL."*
- **Changes**:
  - Network redirect traversal for TikTok (`vt.tiktok.com`, `vm.tiktok.com`, `/t/`).
  - YouTube short link canonicalization (`youtu.be` with `si` parameter stripping).
  - Amazon shortlink expansion (`a.co`, `amzn.to`).
  - Support for `bit.ly`, `tinyurl.com`, `t.co`, and 30+ major redirect services.

### `v1.1.0` (Build 2) — October 22, 2026
**Material 3 Dynamic Theming & Clipboard Detection**
- **User Prompt**:
  > *"Add Material 3 theming, automatic clipboard link detection with a quick-paste button, and a searchable dictionary of known tracking parameters."*
- **Changes**:
  - Material 3 dynamic color scheme with dark/light mode support.
  - Automatic clipboard detection with quick-paste button when URL is copied.
  - Comprehensive database of known tracking parameter definitions.

### `v1.0.0` (Build 1) — October 20, 2026
**Initial Release — Pure On-Device Link Sanitizer**
- **User Prompt**:
  > *"Build an Android app that receives shared links from the Android Share Sheet, strips tracking parameters like utm_source, fbclid, and gclid, and lets you copy or reshare the clean URL."*
- **Changes**:
  - Offline tracker stripping for Google Analytics (`utm_*`), Facebook (`fbclid`), Google Ads (`gclid`), and Twitter (`ref_src`).
  - Clean URL output with one-tap copy and system share button.
  - Instant share-intent ingestion via Android `SEND` action.

---

## Building the Project

```bash
gradle :app:assembleDebug
```
The compiled APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. Pushing `main` to GitHub automatically runs `.github/workflows/release-and-pages.yml` (using GitHub's built-in `GITHUB_TOKEN`) to tag new versions from `ReleaseNotes.kt`, build and publish `ZnepLinkCleaner-v<version>.apk` plus the offline Git bundle and source archives to GitHub Releases, refresh `git_commits.json`, and deploy `https://linkcleaner.znep.com`.
