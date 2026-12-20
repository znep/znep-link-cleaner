# ZnepLinkCleaner — Permanent Agent & Project Standing Instructions

> [!CRITICAL]
> **MANDATORY STANDING INSTRUCTIONS FOR ALL FUTURE TURNS & COMPACTIONS**
> These rules were explicitly established by the project owner (Marc Slemko) and **MUST** be obeyed in every future session:

1. **Vibe-Coded Proof of Concept Messaging**:
   - Always keep clear, visible messaging in both the Android app UI (`CleanScreen.kt`, `RulesScreen.kt`) and on the public web portal (`download_portal/index.html`, `download_portal/repo.html`, `README.md`, `CHANGELOG.md`) that **ZnepLinkCleaner** is a **"Vibe-Coded Proof of Concept"** built iteratively via natural-language prompts.

2. **Full Release Notes History + Triggering User Prompts**:
   - Always include the **complete release notes history** (`v1.0.0` through the latest version) in the Android app (`ReleaseNotes.kt` / `RulesScreen.kt`), the web portal (`download_portal/index.html` and `download_portal/repo.html`), and the Git repository documentation (`README.md` and `CHANGELOG.md`).
   - Every release note entry **MUST** include the `userPrompt` that modified the application. (Do not include conversational prompts or pure documentation/standing-rule edits that did not modify the app itself).
   - Never truncate or remove older releases when adding a new release.

3. **Brand, Logo & Domain Identity (`znep.com`)**:
   - App Name: **`ZnepLinkCleaner`** (synced in `metadata.json`, `res/values/strings.xml`, and `settings.gradle.kts`).
   - Android Package (`applicationId`): **`com.znep.linkcleaner`** (keeping internal `namespace = "com.example"` for source directories).
   - Canonical Web Portal Subdomain: **`https://linkcleaner.znep.com`** (Remove internal DNS setup instructions from the public webpage).
   - Logo Identity: Cyberpunk **`Zlc`** monogram (large Electric Cyan **`Z`** with Neon Purple chromatic glitch + smaller steady **`lc`** subscript), powered by the **5-Mode Randomized Cyberpunk `Z` Glitch & Stunt Engine** (`SEISMIC_JIGGLE`, `SCANLINE_SLICE`, `CYBER_FLIP`, `VOLTAGE_SURGE`, `QUANTUM_BLINK`) in both the Compose UI (`ZlcLogo.kt`) and the web portal (`download_portal/index.html`, `download_portal/repo.html`), while keeping the **`lc`** subscript steady.

4. **Public Web Portal Hosting on GitHub Pages & Versioned APK Downloads (Zero-Token GitHub Actions)**:
   - Canonical production hosting for **`https://linkcleaner.znep.com`** is served exclusively via **GitHub Pages** and **GitHub Releases**, automated by `.github/workflows/release-and-pages.yml` using GitHub's built-in `GITHUB_TOKEN`. Do **NOT** re-introduce a local container HTTP server (`server.py`), Nginx patching watchdog, Gradle pre-build daemon hooks, or container token-scraping scripts.
   - Keep `GITHUB_TOKEN` commented out in `.env.example` so the Android app declares zero active runtime secrets and keeps APK sharing unrestricted.
   - The portal's APK download button (`download_portal/index.html`) **MUST** link directly to the versioned GitHub Releases asset URL (`https://github.com/znep/znep-link-cleaner/releases/download/v<version>/ZnepLinkCleaner-v<version>.apk`) with matching versioned label and `download="ZnepLinkCleaner-v<version>.apk"` attribute so browsers always save the APK with the version in the filename.

5. **Linked Public GitHub Repository (`https://github.com/znep/znep-link-cleaner`), Automated Releases & Prompt-Tracked History (MANDATORY)**:
   - Public GitHub Repository: **`https://github.com/znep/znep-link-cleaner`** (must always be linked in the Android app UI and both linked & embedded via the live interactive GitHub Commit Explorer on `download_portal/index.html` and `download_portal/repo.html`).
   - Every new app version **MUST** update `app/build.gradle.kts`, `ReleaseNotes.kt`, `README.md`, `CHANGELOG.md`, `download_portal/index.html`, and `download_portal/repo.html` with the exact triggering `User Prompt:` and `Changes:`.
   - Pushing `main` via AI Studio's built-in GitHub button automatically triggers `.github/workflows/release-and-pages.yml`, which:
     1. Detects when `HEAD` bumped `versionName` in `app/build.gradle.kts` and its commit message lacks `User Prompt:`, then automatically amends `HEAD` (`scripts/sync_github.py --amend-release-commit --push`) using the canonical title, `User Prompt`, and `Changes` from `ReleaseNotes.kt` (via `--force-with-lease` using `GITHUB_TOKEN`, leaving non-release commits untouched).
     2. Creates the annotated `v<version>` tag on the amended commit if missing, compiles and uploads `ZnepLinkCleaner-v<version>.apk` (plus compatibility alias `ZnepLinkCleaner.apk`, `ZnepLinkCleaner.bundle`, `ZnepLinkCleaner-git.zip`, and `ZnepLinkCleaner-v<version>-source.zip`) to **GitHub Releases**.
     3. Checks out the latest `main` tip in `deploy-pages`, regenerates `download_portal/git_commits.json`, and deploys `https://linkcleaner.znep.com` to **GitHub Pages**.
   - A manual `workflow_dispatch` option (`backfill_prompt_commits`) is also available in `.github/workflows/release-and-pages.yml` to deterministically backfill historical release commits missing `User Prompt:` (after `v26.0`) and move their tags.
   - Non-app documentation, CI/CD, or standing-instruction updates (such as editing `AGENTS.md` or `.github/workflows/release-and-pages.yml`) should be pushed on `main` without bumping `versionCode` unless the Android app itself is modified.

6. **Truthful Status Reporting & Zero-Bloat UX Philosophy**:
   - **Never Falsely Report `[ CLEANED ]`**: Always distinguish modified URLs (`[ CLEANED ]`) from already-clean inputs (`[ ✓ UNCHANGED // ALREADY CLEAN ]` via `result.isUnchanged`, `0 B CHANGED` pill, and `"VERIFIED CLEAN LINK // IDENTICAL TO INPUT"` header) and failed/blocked expansions (`[ UNCHANGED // SEE ADVISORY ]` when expansion or security checks fail without changing the URL). Users must never have to visually diff two identical strings or be misled when an expansion fails.
   - **Zero-Bloat UX**: Avoid unnecessary screens, modals, or toggles. Favor automatic pipeline normalization (Google AMP unwrapping, Amazon `/dp/<ASIN>` path condensation, `fb://native_post/<base64>` offline permalink decoding), native OS hooks (in-place `ACTION_PROCESS_TEXT` text replacement when `EXTRA_PROCESS_TEXT_READONLY == false`), and collapsible progressive disclosure (Redirect Hop Chain inspector).

7. **Untrusted Link Security Invariants**:
   - Always preserve `UrlSecurityValidator` SSRF and DNS-rebinding protection (`SafePublicDns` blocking loopback, RFC1918 private LAN, link-local `169.254.0.0/16`, CGNAT `100.64.0.0/10`, multicast, and IPv6 ULA/site-local ranges on every redirect hop).
   - Enforce strict `http://` and `https://` scheme validation before any network socket connection, while supporting safe offline extraction of embedded `https://` permalinks from `intent://` and `fb://native_post/<base64>` deep links.
   - Keep `FacebookWebViewExpander` strictly sandboxed (`allowFileAccess = false`, `allowContentAccess = false`, `domStorageEnabled = false`, `CookieManager.acceptCookie = false`, restricted exclusively to official HTTPS Meta domains) and preserve anti-phishing advisories (`user@host` credential stripping, Punycode `xn--` homograph alerts, and high-risk executable extension warnings).
