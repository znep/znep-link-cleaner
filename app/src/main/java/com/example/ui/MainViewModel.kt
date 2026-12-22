package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.cleaner.AccessRestrictionDetector
import com.example.cleaner.ArchiveLookupEngine
import com.example.cleaner.ArchiveShareFormatter
import com.example.cleaner.FacebookWebViewExpander
import com.example.cleaner.GiftLinkDiscoveryEngine
import com.example.cleaner.GiftPublisherRegistry
import com.example.cleaner.LinkCleaner
import com.example.cleaner.NetworkTraceEntry
import com.example.cleaner.NetworkTraceRecorder
import com.example.cleaner.SyndicatedReprintDiscoveryEngine
import com.example.cleaner.UrlExpander
import com.example.cleaner.UrlSecurityValidator
import com.example.data.AppDatabase
import com.example.data.BlueskyCredentialState
import com.example.data.BlueskyCredentialsStore
import com.example.data.CleanStats
import com.example.data.CleanedLinkEntity
import com.example.data.NetworkCategoryStatEntity
import com.example.data.NetworkRequestLogEntity
import com.example.data.NetworkTelemetryRepository
import com.example.data.PreferencesManager
import com.example.data.RedditIsolatedProfileManager
import com.example.data.RedditProfileSessionState
import com.example.model.AccessAssessment
import com.example.model.AccessRestrictionType
import com.example.model.ArchiveCandidate
import com.example.model.ArchiveLookupState
import com.example.model.ArchiveProvider
import com.example.model.ArchiveValidationStatus
import com.example.model.CleanResult
import com.example.model.GiftLinkCandidate
import com.example.model.GiftLookupState
import com.example.model.GiftSourcePlatform
import com.example.model.GiftSourceReport
import com.example.model.GiftSourceScanStatus
import com.example.model.SyndicatedLookupState
import com.example.model.SyndicatedRejectedCandidate
import com.example.model.SyndicatedReprintCandidate
import com.example.model.SyndicatedSourcePlatform
import com.example.model.SyndicatedSourceReport
import com.example.model.SyndicatedSourceScanStatus
import com.example.ui.components.formatSingleArchiveCheckDetails
import com.example.cleaner.NetworkTraceEvent
import com.example.ui.glitchr.GlitchrSuccessEvaluator
import com.example.ui.glitchr.GlitchrSuccessSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

sealed class UiEvent {
    data class ShowToast(val message: String) : UiEvent()
    data class LinkCopied(
        val text: String,
        val toastMessage: String = "Clean link copied to clipboard!"
    ) : UiEvent()
    data object FinishActivity : UiEvent()
}

enum class SampleType {
    PAYWALLED_ARTICLE,
    REDDIT,
    TIKTOK_SHARE,
    FACEBOOK_META,
    INSTAGRAM,
    AMAZON,
    YOUTUBE,
    MARKETING_UTM,
    TWITTER_X
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val dao = db.cleanedLinkDao()
    private val telemetryRepository = NetworkTelemetryRepository(db.networkTelemetryDao())
    private val prefs = PreferencesManager(application)
    private val blueskyCredentialsStore = BlueskyCredentialsStore(application)
    private val redditProfileManager = RedditIsolatedProfileManager(application)

    val autoCopyOnShare = prefs.autoCopyOnShare
    val autoCloseAfterReshare = prefs.autoCloseAfterReshare
    val keepAmazonAffiliate = prefs.keepAmazonAffiliate
    val includeAmazonProductName = prefs.includeAmazonProductName
    val strictMode = prefs.strictMode
    val enableFacebookWebViewExpansion = prefs.enableFacebookWebViewExpansion
    val offlineOnlyMode = prefs.offlineOnlyMode
    val enableGlitchrOverlay = prefs.enableGlitchrOverlay
    val blueskyCredentialState: StateFlow<BlueskyCredentialState> = blueskyCredentialsStore.state
    val redditProfileState: StateFlow<RedditProfileSessionState> = redditProfileManager.state

    private val _showRedditLoginDialog = MutableStateFlow(false)
    val showRedditLoginDialog: StateFlow<Boolean> = _showRedditLoginDialog.asStateFlow()
    private var recheckGiftLinksAfterRedditLogin = false

    val history: StateFlow<List<CleanedLinkEntity>> = dao.getAllLinks()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val stats: StateFlow<CleanStats> = dao.getStats()
        .stateIn(viewModelScope, SharingStarted.Lazily, CleanStats(0, 0, 0))

    val networkCategoryStats: StateFlow<List<NetworkCategoryStatEntity>> = telemetryRepository.categoryStats
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val networkRequestLogs: StateFlow<List<NetworkRequestLogEntity>> = telemetryRepository.recentLogs
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val totalStoredLogCount: StateFlow<Int> = telemetryRepository.totalLogCount
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _cleanResult = MutableStateFlow<CleanResult?>(null)
    val cleanResult: StateFlow<CleanResult?> = _cleanResult.asStateFlow()

    private val _isExpanding = MutableStateFlow(false)
    val isExpanding: StateFlow<Boolean> = _isExpanding.asStateFlow()

    private val _isFromShareIntent = MutableStateFlow(false)
    val isFromShareIntent: StateFlow<Boolean> = _isFromShareIntent.asStateFlow()

    private val _accessAssessment = MutableStateFlow<AccessAssessment?>(null)
    val accessAssessment: StateFlow<AccessAssessment?> = _accessAssessment.asStateFlow()

    private val _archiveLookupState = MutableStateFlow<ArchiveLookupState>(ArchiveLookupState.Idle)
    val archiveLookupState: StateFlow<ArchiveLookupState> = _archiveLookupState.asStateFlow()

    private val _giftLookupState = MutableStateFlow<GiftLookupState>(GiftLookupState.Idle)
    val giftLookupState: StateFlow<GiftLookupState> = _giftLookupState.asStateFlow()

    private val _syndicatedLookupState = MutableStateFlow<SyndicatedLookupState>(SyndicatedLookupState.Idle)
    val syndicatedLookupState: StateFlow<SyndicatedLookupState> = _syndicatedLookupState.asStateFlow()

    private val _isCheckingAccess = MutableStateFlow(false)

    val networkTraceEntries: StateFlow<List<NetworkTraceEntry>> = NetworkTraceRecorder.entries
    val liveNetworkEvents: SharedFlow<NetworkTraceEvent> = NetworkTraceRecorder.liveEvents

    val isNetworkActivityRunning: StateFlow<Boolean> = combine(
        _isExpanding,
        _isCheckingAccess,
        _archiveLookupState,
        _giftLookupState,
        _syndicatedLookupState
    ) { expanding, checkingAccess, archiveState, giftState, syndicatedState ->
        expanding ||
            checkingAccess ||
            archiveState is ArchiveLookupState.Searching ||
            giftState is GiftLookupState.Searching ||
            syndicatedState is SyndicatedLookupState.Searching
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    private val glitchrSuccessIdGen = AtomicLong(0L)
    private val _glitchrSuccessSignals = MutableSharedFlow<GlitchrSuccessSignal>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val glitchrSuccessSignals: SharedFlow<GlitchrSuccessSignal> = _glitchrSuccessSignals.asSharedFlow()

    private var accessCheckJob: Job? = null
    private var archiveLookupJob: Job? = null
    private var giftLookupJob: Job? = null
    private var syndicatedLookupJob: Job? = null

    private val _uiEvents = MutableSharedFlow<UiEvent>()
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    init {
        NetworkTraceRecorder.setPersistenceListener { entry, outcome ->
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    telemetryRepository.recordEntry(
                        entry = entry,
                        outcome = outcome,
                        appVersion = BuildConfig.VERSION_NAME
                    )
                } catch (_: Exception) {
                    // Never allow local telemetry persistence errors to disrupt live link operations
                }
            }
        }
        viewModelScope.launch {
            redditProfileManager.refreshLocalSessionState()
        }
    }

    override fun onCleared() {
        super.onCleared()
        NetworkTraceRecorder.setPersistenceListener(null)
    }

    fun updateInputText(text: String) {
        _inputText.value = text.take(UrlSecurityValidator.MAX_INPUT_LENGTH)
    }

    fun clearInput() {
        accessCheckJob?.cancel()
        archiveLookupJob?.cancel()
        giftLookupJob?.cancel()
        syndicatedLookupJob?.cancel()
        _inputText.value = ""
        _cleanResult.value = null
        _isExpanding.value = false
        _isCheckingAccess.value = false
        _isFromShareIntent.value = false
        _accessAssessment.value = null
        _archiveLookupState.value = ArchiveLookupState.Idle
        _giftLookupState.value = GiftLookupState.Idle
        _syndicatedLookupState.value = SyndicatedLookupState.Idle
    }

    fun processInputText(text: String, isSharedIntent: Boolean = false) {
        val trimmed = text.trim().take(UrlSecurityValidator.MAX_INPUT_LENGTH)
        if (trimmed.isEmpty()) return

        accessCheckJob?.cancel()
        archiveLookupJob?.cancel()
        giftLookupJob?.cancel()
        syndicatedLookupJob?.cancel()
        _accessAssessment.value = null
        _archiveLookupState.value = ArchiveLookupState.Idle
        _giftLookupState.value = GiftLookupState.Idle
        _syndicatedLookupState.value = SyndicatedLookupState.Idle

        _inputText.value = trimmed
        _isFromShareIntent.value = isSharedIntent

        viewModelScope.launch {
            val isOfflineOnly = offlineOnlyMode.value
            val includeProductName = includeAmazonProductName.value
            // First immediate offline clean
            val initial = LinkCleaner.cleanText(
                inputText = trimmed,
                keepAmazonAffiliate = keepAmazonAffiliate.value,
                includeAmazonProductName = includeProductName,
                strictMode = strictMode.value,
                offlineOnlyMode = isOfflineOnly
            )
            _cleanResult.value = initial

            // If any URL in the text is a redirect / shortener link (including Reddit /r/<sub>/s/<id>),
            // Facebook share link, or bare Amazon /dp/<ASIN> link needing a product name lookup,
            // expand/enrich it asynchronously unless Offline-Only Mode is active
            val extractedUrls = LinkCleaner.extractLinks(trimmed)
            val requiresNetworkExpansion = extractedUrls.any {
                UrlExpander.shouldExpand(it) || FacebookWebViewExpander.isFacebookShareLink(it)
            } || UrlExpander.shouldExpand(trimmed) || FacebookWebViewExpander.isFacebookShareLink(trimmed)
            val needsAmazonTitleLookup = includeProductName && LinkCleaner.isBareAmazonProductUrl(initial.cleanedUrl)

            if (!isOfflineOnly && (requiresNetworkExpansion || needsAmazonTitleLookup)) {
                _isExpanding.value = true
                val expandedResult = LinkCleaner.cleanTextAsync(
                    inputText = trimmed,
                    context = getApplication(),
                    enableFacebookWebView = enableFacebookWebViewExpansion.value,
                    keepAmazonAffiliate = keepAmazonAffiliate.value,
                    includeAmazonProductName = includeProductName,
                    strictMode = strictMode.value,
                    offlineOnlyMode = false
                )
                _cleanResult.value = expandedResult
                _isExpanding.value = false

                emitGlitchrSuccessIfEarned(
                    GlitchrSuccessEvaluator.evaluateExpandedCleanResult(
                        result = expandedResult,
                        signalId = glitchrSuccessIdGen.incrementAndGet()
                    )
                )

                saveResultToDatabase(expandedResult)
                handleAutoCopy(expandedResult, isSharedIntent)
                startAccessAssessment(expandedResult.cleanedUrl, offlineOnlyMode = false)
            } else {
                saveResultToDatabase(initial)
                handleAutoCopy(initial, isSharedIntent)
                startAccessAssessment(initial.cleanedUrl, offlineOnlyMode = isOfflineOnly)
            }
        }
    }

    /**
     * Cleans selected text for Android's editable ACTION_PROCESS_TEXT write-back
     * so the highlighted link is replaced in-place inside the host app with zero UI switch.
     * If the selected link is an HTTP-redirect shortener (such as Reddit /r/<sub>/s/<id> or bit.ly)
     * and Offline-Only Mode is disabled, performs a fast bounded network expansion.
     */
    fun cleanSynchronouslyForInPlaceReplacement(text: String): CleanResult {
        val bounded = text.take(UrlSecurityValidator.MAX_INPUT_LENGTH)
        val isOfflineOnly = offlineOnlyMode.value
        val includeProductName = includeAmazonProductName.value
        val urls = LinkCleaner.extractLinks(bounded)
        val shouldExpandOverNetwork = !isOfflineOnly && urls.any {
            UrlExpander.shouldExpand(it) || (includeProductName && LinkCleaner.isBareAmazonProductUrl(it))
        }

        val result = if (shouldExpandOverNetwork) {
            try {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeout(3500L) {
                        LinkCleaner.cleanTextAsync(
                            inputText = bounded,
                            context = null,
                            enableFacebookWebView = false,
                            keepAmazonAffiliate = keepAmazonAffiliate.value,
                            includeAmazonProductName = includeProductName,
                            strictMode = strictMode.value,
                            offlineOnlyMode = false
                        )
                    }
                }
            } catch (_: Exception) {
                LinkCleaner.cleanText(
                    inputText = bounded,
                    keepAmazonAffiliate = keepAmazonAffiliate.value,
                    includeAmazonProductName = includeProductName,
                    strictMode = strictMode.value,
                    offlineOnlyMode = isOfflineOnly
                )
            }
        } else {
            LinkCleaner.cleanText(
                inputText = bounded,
                keepAmazonAffiliate = keepAmazonAffiliate.value,
                includeAmazonProductName = includeProductName,
                strictMode = strictMode.value,
                offlineOnlyMode = isOfflineOnly
            )
        }
        viewModelScope.launch {
            saveResultToDatabase(result)
        }
        return result
    }

    /**
     * Explicitly expands the current shortlink on-demand (e.g., when Offline-Only Mode deferred automatic expansion).
     */
    fun expandCurrentLinkNow() {
        val currentInput = _inputText.value.trim()
        if (currentInput.isEmpty()) return

        viewModelScope.launch {
            _isExpanding.value = true
            val expandedResult = LinkCleaner.cleanTextAsync(
                inputText = currentInput,
                context = getApplication(),
                enableFacebookWebView = enableFacebookWebViewExpansion.value,
                keepAmazonAffiliate = keepAmazonAffiliate.value,
                includeAmazonProductName = includeAmazonProductName.value,
                strictMode = strictMode.value,
                offlineOnlyMode = false
            )
            _cleanResult.value = expandedResult
            _isExpanding.value = false
            emitGlitchrSuccessIfEarned(
                GlitchrSuccessEvaluator.evaluateExpandedCleanResult(
                    result = expandedResult,
                    signalId = glitchrSuccessIdGen.incrementAndGet()
                )
            )
            saveResultToDatabase(expandedResult)
            startAccessAssessment(expandedResult.cleanedUrl, offlineOnlyMode = false)
        }
    }

    /**
     * Orthogonal access check: runs Stage A offline known-publisher detection immediately,
     * then Stage B bounded HTTP/HTML probing asynchronously unless Offline-Only Mode is active.
     */
    private fun startAccessAssessment(cleanedUrl: String, offlineOnlyMode: Boolean) {
        accessCheckJob?.cancel()
        archiveLookupJob?.cancel()
        giftLookupJob?.cancel()
        syndicatedLookupJob?.cancel()
        _archiveLookupState.value = ArchiveLookupState.Idle
        _giftLookupState.value = GiftLookupState.Idle
        _syndicatedLookupState.value = SyndicatedLookupState.Idle

        if (cleanedUrl.isBlank() || !UrlSecurityValidator.isSafeHttpUrl(cleanedUrl)) {
            _accessAssessment.value = null
            return
        }

        val offlineResult = AccessRestrictionDetector.assessOffline(cleanedUrl, offlineOnlyMode)
        _accessAssessment.value = offlineResult

        if (!offlineOnlyMode) {
            accessCheckJob = viewModelScope.launch {
                _isCheckingAccess.value = true
                try {
                    val liveResult = AccessRestrictionDetector.assessLive(cleanedUrl, offlineOnlyMode = false)
                    if (_cleanResult.value?.cleanedUrl == cleanedUrl) {
                        _accessAssessment.value = liveResult
                    }
                } finally {
                    _isCheckingAccess.value = false
                }
            }
        } else {
            _isCheckingAccess.value = false
        }
    }

    /**
     * Unified recovery trigger: searches all 4 trust-ranked archives, free syndicated reprints
     * (Bing News RSS, Google News RSS, DuckDuckGo HTML), AND (when the publisher supports
     * subscriber gift links and the URL isn't already gifted) Bluesky, HN & Reddit in parallel.
     */
    fun searchArchivesForCurrentLink() {
        val cleanedUrl = _cleanResult.value?.cleanedUrl?.trim().orEmpty()
        if (cleanedUrl.isEmpty() || !UrlSecurityValidator.isSafeHttpUrl(cleanedUrl)) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowToast("No valid HTTP/HTTPS link to search"))
            }
            return
        }

        // Launch shared gift-link discovery concurrently when publisher supports gifting
        val profile = GiftPublisherRegistry.findProfileForUrl(cleanedUrl)
        val alreadyGifted = _accessAssessment.value?.alreadyHasGiftToken == true
        if (profile != null && !alreadyGifted) {
            searchGiftLinksForCurrentLink()
        }

        // Launch free syndicated reprint discovery concurrently for any publisher
        searchSyndicatedReprintsForCurrentLink()

        archiveLookupJob?.cancel()
        val initialPlaceholders = ArchiveProvider.entries
            .sortedBy { it.trustRank }
            .map { provider ->
                ArchiveCandidate(
                    provider = provider,
                    archiveUrl = "",
                    validationStatus = ArchiveValidationStatus.CHECKING,
                    statusDetail = "Querying ${provider.displayName}..."
                )
            }
        _archiveLookupState.value = ArchiveLookupState.Searching(cleanedUrl, initialPlaceholders)

        archiveLookupJob = viewModelScope.launch {
            val finalResults = ArchiveLookupEngine.lookupAllArchives(
                cleanedUrl = cleanedUrl,
                onProviderUpdate = { updatedCandidate ->
                    _archiveLookupState.update { current ->
                        if (current is ArchiveLookupState.Searching && current.targetUrl == cleanedUrl) {
                            val updatedList = current.candidates
                                .map { existing ->
                                    if (existing.provider == updatedCandidate.provider) updatedCandidate else existing
                                }
                                .sortedBy { it.provider.trustRank }
                            ArchiveLookupState.Searching(cleanedUrl, updatedList)
                        } else {
                            current
                        }
                    }
                }
            )
            if (_cleanResult.value?.cleanedUrl == cleanedUrl) {
                _archiveLookupState.value = ArchiveLookupState.Completed(cleanedUrl, finalResults)
                emitGlitchrSuccessIfEarned(
                    GlitchrSuccessEvaluator.evaluateArchiveCompletion(
                        candidates = finalResults,
                        signalId = glitchrSuccessIdGen.incrementAndGet()
                    )
                )
            }
        }
    }

    /**
     * Searches Bluesky, Hacker News, and Reddit concurrently for subscriber-shared gift links
     * matching the current article, cleans tracking parameters while preserving the gift token,
     * and live-verifies that discovered gift links have not expired.
     */
    fun searchGiftLinksForCurrentLink() {
        val cleanedUrl = _cleanResult.value?.cleanedUrl?.trim().orEmpty()
        val profile = GiftPublisherRegistry.findProfileForUrl(cleanedUrl) ?: return
        val detectedTitle = _accessAssessment.value?.detectedTitle
        val webSearchLinks = GiftPublisherRegistry.buildWebSearchHandoffLinks(cleanedUrl, profile, detectedTitle)

        giftLookupJob?.cancel()
        val initialReports = GiftSourcePlatform.entries
            .sortedBy { it.rank }
            .map { platform ->
                GiftSourceReport(
                    platform = platform,
                    status = GiftSourceScanStatus.CHECKING,
                    shortStatusLabel = "SCANNING...",
                    detail = "Searching ${platform.displayName} for ${profile.displayName} gift links..."
                )
            }

        _giftLookupState.value = GiftLookupState.Searching(
            targetUrl = cleanedUrl,
            publisherName = profile.displayName,
            sourceReports = initialReports,
            candidates = emptyList(),
            webSearchLinks = webSearchLinks
        )

        giftLookupJob = viewModelScope.launch {
            val outcome = GiftLinkDiscoveryEngine.discoverGiftLinks(
                targetUrl = cleanedUrl,
                profile = profile,
                detectedTitle = detectedTitle,
                blueskyJwtProvider = { forceRefresh ->
                    blueskyCredentialsStore.getValidAccessJwt(forceRefresh = forceRefresh)
                },
                redditClient = redditProfileManager,
                onSourceReportUpdate = { report ->
                    _giftLookupState.update { current ->
                        if (current is GiftLookupState.Searching && current.targetUrl == cleanedUrl) {
                            val updatedReports = current.sourceReports
                                .map { existing ->
                                    if (existing.platform == report.platform) report else existing
                                }
                                .sortedBy { it.platform.rank }
                            current.copy(sourceReports = updatedReports)
                        } else {
                            current
                        }
                    }
                },
                onCandidatesUpdate = { updatedCandidates ->
                    _giftLookupState.update { current ->
                        if (current is GiftLookupState.Searching && current.targetUrl == cleanedUrl) {
                            current.copy(candidates = updatedCandidates)
                        } else {
                            current
                        }
                    }
                }
            )
            if (_cleanResult.value?.cleanedUrl == cleanedUrl) {
                _giftLookupState.value = GiftLookupState.Completed(
                    targetUrl = cleanedUrl,
                    publisherName = profile.displayName,
                    sourceReports = outcome.sourceReports,
                    candidates = outcome.candidates,
                    webSearchLinks = webSearchLinks
                )
                emitGlitchrSuccessIfEarned(
                    GlitchrSuccessEvaluator.evaluateGiftCompletion(
                        publisherName = profile.displayName,
                        candidates = outcome.candidates,
                        signalId = glitchrSuccessIdGen.incrementAndGet()
                    )
                )
            }
        }
    }

    fun copyGiftLink(candidate: GiftLinkCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.giftUrl)) return
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Gift Link", candidate.giftUrl))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = candidate.giftUrl,
                    toastMessage = "Copied clean ${candidate.publisherName} gift link!"
                )
            )
        }
    }

    fun buildGiftBundleText(candidate: GiftLinkCandidate): String {
        val cleanedUrl = _cleanResult.value?.cleanedUrl.orEmpty()
        val assessment = _accessAssessment.value
        val restrictionType = assessment?.restrictionType ?: AccessRestrictionType.PAYWALL
        val bestTitle = ArchiveShareFormatter.selectBestTitle(
            archiveTitle = candidate.extractedTitle,
            originalProbeTitle = assessment?.detectedTitle
        )
        return ArchiveShareFormatter.formatGiftClipboardBundle(
            originalUrl = cleanedUrl,
            giftUrl = candidate.giftUrl,
            publisherName = candidate.publisherName,
            sourceLabel = candidate.sourcePlatform.displayName,
            restrictionType = restrictionType,
            title = bestTitle
        )
    }

    fun copyGiftBundle(candidate: GiftLinkCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.giftUrl)) return
        val bundle = buildGiftBundleText(candidate)
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Gift Bundle", bundle))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = bundle,
                    toastMessage = "Copied original + ${candidate.publisherName} gift link!"
                )
            )
        }
    }

    fun shareGiftBundle(context: Context, candidate: GiftLinkCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.giftUrl)) return
        shareLink(context, buildGiftBundleText(candidate))
    }

    /**
     * Searches public on-device news feeds and web search (Bing News RSS, Google News RSS,
     * DuckDuckGo HTML) for strictly verified, non-paywalled syndicated reprints across any
     * publisher.
     */
    fun searchSyndicatedReprintsForCurrentLink() {
        val cleanedUrl = _cleanResult.value?.cleanedUrl?.trim().orEmpty()
        if (cleanedUrl.isEmpty() || !UrlSecurityValidator.isSafeHttpUrl(cleanedUrl)) return

        val assessment = _accessAssessment.value
        val fingerprint = SyndicatedReprintDiscoveryEngine.extractArticleFingerprint(cleanedUrl, assessment)
        val webSearchLinks = SyndicatedReprintDiscoveryEngine.buildWebSearchHandoffLinks(cleanedUrl, assessment)

        syndicatedLookupJob?.cancel()
        val initialReports = SyndicatedSourcePlatform.entries
            .sortedBy { it.rank }
            .map { platform ->
                SyndicatedSourceReport(
                    platform = platform,
                    status = SyndicatedSourceScanStatus.CHECKING,
                    shortStatusLabel = "SCANNING...",
                    detail = "Searching ${platform.displayName} for free syndicated reprints..."
                )
            }

        _syndicatedLookupState.value = SyndicatedLookupState.Searching(
            targetUrl = cleanedUrl,
            fingerprintHeadline = fingerprint?.headline,
            sourceReports = initialReports,
            candidates = emptyList(),
            rejectedCandidates = emptyList(),
            webSearchLinks = webSearchLinks
        )

        syndicatedLookupJob = viewModelScope.launch {
            val outcome = SyndicatedReprintDiscoveryEngine.discoverSyndicatedReprints(
                targetUrl = cleanedUrl,
                assessment = _accessAssessment.value ?: assessment,
                onSourceReportUpdate = { report ->
                    _syndicatedLookupState.update { current ->
                        if (current is SyndicatedLookupState.Searching && current.targetUrl == cleanedUrl) {
                            val updatedReports = current.sourceReports
                                .map { existing ->
                                    if (existing.platform == report.platform) report else existing
                                }
                                .sortedBy { it.platform.rank }
                            current.copy(sourceReports = updatedReports)
                        } else {
                            current
                        }
                    }
                },
                onCandidatesUpdate = { updatedCandidates ->
                    _syndicatedLookupState.update { current ->
                        if (current is SyndicatedLookupState.Searching && current.targetUrl == cleanedUrl) {
                            current.copy(candidates = updatedCandidates)
                        } else {
                            current
                        }
                    }
                }
            )
            if (_cleanResult.value?.cleanedUrl == cleanedUrl) {
                _syndicatedLookupState.value = SyndicatedLookupState.Completed(
                    targetUrl = cleanedUrl,
                    fingerprintHeadline = outcome.fingerprintHeadline,
                    sourceReports = outcome.sourceReports,
                    candidates = outcome.candidates,
                    rejectedCandidates = outcome.rejectedCandidates,
                    webSearchLinks = outcome.webSearchLinks
                )
                emitGlitchrSuccessIfEarned(
                    GlitchrSuccessEvaluator.evaluateReprintCompletion(
                        candidates = outcome.candidates,
                        signalId = glitchrSuccessIdGen.incrementAndGet()
                    )
                )
            }
        }
    }

    fun copySyndicatedReprintLink(candidate: SyndicatedReprintCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.reprintUrl)) return
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Syndicated Reprint", candidate.reprintUrl))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = candidate.reprintUrl,
                    toastMessage = "Copied free ${candidate.outletName} reprint link!"
                )
            )
        }
    }

    fun copyFilteredCandidateLink(candidate: SyndicatedRejectedCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.url)) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowToast("Blocked unsafe non-HTTP/HTTPS URL scheme"))
            }
            return
        }
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Filtered Candidate", candidate.url))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = candidate.url,
                    toastMessage = "Copied ${candidate.outletName} link!"
                )
            )
        }
    }

    fun buildSyndicatedBundleText(candidate: SyndicatedReprintCandidate): String {
        val cleanedUrl = _cleanResult.value?.cleanedUrl.orEmpty()
        val assessment = _accessAssessment.value
        val restrictionType = assessment?.restrictionType ?: AccessRestrictionType.PAYWALL
        val bestTitle = ArchiveShareFormatter.selectBestTitle(
            archiveTitle = candidate.extractedTitle,
            originalProbeTitle = assessment?.detectedTitle
        )
        return ArchiveShareFormatter.formatSyndicatedClipboardBundle(
            originalUrl = cleanedUrl,
            reprintUrl = candidate.reprintUrl,
            outletName = candidate.outletName,
            restrictionType = restrictionType,
            title = bestTitle
        )
    }

    fun copySyndicatedBundle(candidate: SyndicatedReprintCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.reprintUrl)) return
        val bundle = buildSyndicatedBundleText(candidate)
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Reprint Bundle", bundle))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = bundle,
                    toastMessage = "Copied original + ${candidate.outletName} free reprint!"
                )
            )
        }
    }

    fun shareSyndicatedBundle(context: Context, candidate: SyndicatedReprintCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.reprintUrl)) return
        shareLink(context, buildSyndicatedBundleText(candidate))
    }

    fun verifyAndSaveBlueskyCredentials(handle: String, appPassword: String) {
        viewModelScope.launch {
            val result = blueskyCredentialsStore.verifyAndSave(handle, appPassword)
            _uiEvents.emit(UiEvent.ShowToast(result.message))
        }
    }

    fun clearBlueskyCredentials() {
        blueskyCredentialsStore.clearCredentials()
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.ShowToast("Bluesky credentials cleared"))
        }
    }

    fun openRedditLoginDialog(recheckGiftLinksOnSuccess: Boolean = false) {
        if (!redditProfileManager.isMultiProfileSupported) {
            viewModelScope.launch {
                _uiEvents.emit(
                    UiEvent.ShowToast("Update Android System WebView to enable Multi-Profile Reddit sign-in")
                )
            }
            return
        }
        recheckGiftLinksAfterRedditLogin = recheckGiftLinksOnSuccess
        _showRedditLoginDialog.value = true
    }

    fun dismissRedditLoginDialog() {
        _showRedditLoginDialog.value = false
    }

    fun verifyRedditProfileSession() {
        viewModelScope.launch {
            val username = redditProfileManager.verifySession()
            if (!username.isNullOrBlank()) {
                _showRedditLoginDialog.value = false
                _uiEvents.emit(UiEvent.ShowToast("Signed into Reddit isolated profile as u/$username"))
                if (recheckGiftLinksAfterRedditLogin || _giftLookupState.value !is GiftLookupState.Idle) {
                    recheckGiftLinksAfterRedditLogin = false
                    searchGiftLinksForCurrentLink()
                }
            } else {
                val msg = redditProfileManager.state.value.statusMessage
                    ?: "Reddit session not verified yet — finish logging in and tap I'm Signed In."
                _uiEvents.emit(UiEvent.ShowToast(msg))
            }
        }
    }

    fun signOutRedditProfile() {
        viewModelScope.launch {
            redditProfileManager.signOutAndWipeProfile()
            _uiEvents.emit(UiEvent.ShowToast("Signed out & wiped isolated Reddit profile"))
        }
    }

    /**
     * Builds the structured clipboard/share text bundling the labeled original URL,
     * the archival URL, and the article title whenever it is not already represented in the URL.
     */
    fun buildArchiveBundleText(candidate: ArchiveCandidate): String {
        val cleanedUrl = _cleanResult.value?.cleanedUrl.orEmpty()
        val assessment = _accessAssessment.value
        val restrictionType = assessment?.restrictionType ?: AccessRestrictionType.PAYWALL
        val bestTitle = ArchiveShareFormatter.selectBestTitle(
            archiveTitle = candidate.extractedTitle,
            originalProbeTitle = assessment?.detectedTitle
        )
        return ArchiveShareFormatter.formatClipboardBundle(
            originalUrl = cleanedUrl,
            archiveUrl = candidate.archiveUrl,
            providerName = candidate.provider.displayName,
            restrictionType = restrictionType,
            title = bestTitle
        )
    }

    fun copyArchiveBundle(candidate: ArchiveCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.archiveUrl)) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowToast("No valid archive link available to copy"))
            }
            return
        }
        val bundle = buildArchiveBundleText(candidate)
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Archive Bundle", bundle))

        val label = (_accessAssessment.value?.clipboardRestrictionLabel ?: "Paywalled").lowercase()
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = bundle,
                    toastMessage = "Copied $label link + ${candidate.provider.displayName} archive!"
                )
            )
        }
    }

    fun shareArchiveBundle(context: Context, candidate: ArchiveCandidate) {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidate.archiveUrl)) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowToast("No valid archive link available to share"))
            }
            return
        }
        val bundle = buildArchiveBundleText(candidate)
        shareLink(context, bundle)
    }

    fun buildCondensedNetworkTrace(): String {
        return NetworkTraceRecorder.exportCondensedText(
            appVersion = BuildConfig.VERSION_NAME,
            buildNumber = BuildConfig.VERSION_CODE
        )
    }

    fun copyArchiveCheckDetails(candidate: ArchiveCandidate) {
        val text = formatSingleArchiveCheckDetails(candidate)
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Archive Check", text))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = text,
                    toastMessage = "Copied ${candidate.provider.displayName} check details!"
                )
            )
        }
    }

    fun copyCondensedNetworkTrace() {
        val trace = buildCondensedNetworkTrace()
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner Network Trace", trace))
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = trace,
                    toastMessage = "Copied condensed network trace (${NetworkTraceRecorder.snapshot().size} entries)!"
                )
            )
        }
    }

    fun shareCondensedNetworkTrace(context: Context) {
        val trace = buildCondensedNetworkTrace()
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_SUBJECT, "ZnepLinkCleaner v${BuildConfig.VERSION_NAME} Network Trace")
            putExtra(Intent.EXTRA_TEXT, trace)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, "Export Network Trace via")
        shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(shareIntent)
    }

    fun saveCondensedNetworkTraceToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val trace = buildCondensedNetworkTrace()
            val saved = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(trace.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                } catch (_: Exception) {
                    false
                }
            }
            _uiEvents.emit(
                UiEvent.ShowToast(
                    if (saved) "Saved condensed network trace!" else "Unable to save trace file"
                )
            )
        }
    }

    fun clearNetworkTrace() {
        NetworkTraceRecorder.clear()
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.ShowToast("Cleared network trace buffer"))
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Persistent Local HTTP Telemetry Stats & Export (Stats Tab)
    // ─────────────────────────────────────────────────────────────────────────────

    fun copyTelemetrySummary() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                telemetryRepository.exportCondensedTextSummary(
                    appVersion = BuildConfig.VERSION_NAME,
                    buildNumber = BuildConfig.VERSION_CODE
                )
            }
            val context = getApplication<Application>()
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("ZnepLinkCleaner HTTP Telemetry Summary", summary))
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = summary,
                    toastMessage = "Copied HTTP telemetry summary to clipboard!"
                )
            )
        }
    }

    fun shareTelemetryJsonReport(context: Context) {
        viewModelScope.launch {
            val json = withContext(Dispatchers.IO) {
                telemetryRepository.exportJsonReport(
                    appVersion = BuildConfig.VERSION_NAME,
                    buildNumber = BuildConfig.VERSION_CODE
                )
            }
            val sendIntent = Intent().apply {
                action = Intent.ACTION_SEND
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    "ZnepLinkCleaner v${BuildConfig.VERSION_NAME} HTTP Telemetry Report (JSON)"
                )
                putExtra(Intent.EXTRA_TEXT, json)
                type = "text/plain"
            }
            val shareIntent = Intent.createChooser(sendIntent, "Export HTTP Telemetry JSON via")
            shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(shareIntent)
        }
    }

    fun saveTelemetryJsonReportToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val json = telemetryRepository.exportJsonReport(
                        appVersion = BuildConfig.VERSION_NAME,
                        buildNumber = BuildConfig.VERSION_CODE
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                } catch (_: Exception) {
                    false
                }
            }
            _uiEvents.emit(
                UiEvent.ShowToast(
                    if (saved) "Saved HTTP telemetry JSON report!" else "Unable to save telemetry report"
                )
            )
        }
    }

    fun resetTelemetryStats() {
        viewModelScope.launch(Dispatchers.IO) {
            telemetryRepository.clearAll()
            _uiEvents.emit(UiEvent.ShowToast("Cleared all local HTTP telemetry stats and logs"))
        }
    }

    private suspend fun saveResultToDatabase(result: CleanResult) {
        if (result.cleanedUrl.isNotEmpty() && UrlSecurityValidator.isSafeHttpUrl(result.cleanedUrl)) {
            val summary = if (result.expandedFromUrl != null) {
                "Expanded shortlink, " + result.strippedParams.joinToString(", ") { it.key }
            } else {
                result.strippedParams.joinToString(", ") { it.key }
            }
            dao.insertLink(
                CleanedLinkEntity(
                    originalUrl = result.originalUrl,
                    cleanedUrl = result.cleanedUrl,
                    domain = result.domain,
                    strippedCount = result.strippedParams.size + (if (result.expandedFromUrl != null) 1 else 0),
                    strippedParamsSummary = summary.trimEnd(',', ' '),
                    bytesSaved = result.bytesSaved
                )
            )
        }
    }

    private suspend fun handleAutoCopy(result: CleanResult, isSharedIntent: Boolean) {
        if (isSharedIntent && autoCopyOnShare.value && result.cleanedUrl.isNotEmpty()) {
            copyToClipboard(result.cleanedUrl, showToast = false)
            _uiEvents.emit(UiEvent.LinkCopied(result.cleanedUrl))
        }
    }

    fun copyToClipboard(text: String, showToast: Boolean = true) {
        val context = getApplication<Application>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("ZnepLinkCleaner", text)
        clipboard.setPrimaryClip(clip)

        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.LinkCopied(
                    text = text,
                    toastMessage = if (showToast) "Copied clean link to clipboard!" else ""
                )
            )
        }
    }

    fun shareLink(context: Context, text: String) {
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        val shareIntent = Intent.createChooser(sendIntent, "Share Clean Link via")
        shareIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(shareIntent)

        if (_isFromShareIntent.value && autoCloseAfterReshare.value) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.FinishActivity)
            }
        }
    }

    fun openInBrowser(context: Context, url: String) {
        if (!UrlSecurityValidator.isSafeHttpUrl(url)) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowToast("Blocked unsafe non-HTTP/HTTPS URL scheme"))
            }
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url.trim())).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowToast("Unable to open browser for this link"))
            }
        }
    }

    fun loadSample(type: SampleType) {
        val sample = when (type) {
            SampleType.PAYWALLED_ARTICLE ->
                "https://www.nytimes.com/2026/11/10/technology/ai-chips-energy-grid.html?smid=nytcore-ios-share&utm_source=twitter&utm_medium=social"
            SampleType.REDDIT ->
                "https://www.reddit.com/r/Seattle/comments/1abc234/sunset_over_puget_sound_from_kerry_park/?%24deep_link=true&correlation_id=9f8e7d6c-5b4a-3210&ref=share&ref_source=link&share_id=XyZ987654&shrid=ab12cd34&utm_source=share&utm_medium=android_app"
            SampleType.TIKTOK_SHARE ->
                "https://www.tiktok.com/@creator/video/7345678901234567890?_r=1&_t=8Wxyz&is_from_webapp=1&sender_device=pc&share_app_id=1233&share_link_id=abc123xyz"
            SampleType.FACEBOOK_META ->
                "https://www.facebook.com/share/p/18V4XJ9abc/?mibextid=wwXIfr"
            SampleType.INSTAGRAM ->
                "https://www.instagram.com/reel/DC123456789/?igsh=MTNmeXFuZzF3ejJveA==&knvt=MTNmeXFuZzF3ejJveA==&exln=MTNmeXFuZzF3ejJveA==&obrf=1"
            SampleType.AMAZON ->
                "https://www.amazon.com/Apple-AirPods-Wireless-Earbuds-Charging/dp/B08N5WRWNW/ref=sr_1_1?lv=shuf&social_share=cm_sw_r_apan_dp_KYB0TVEKPC1ZC30V8P5Q&channelId=704&plpRedirect=mhFallback&crid=289EHQ99W&keywords=airpods&tag=affiliate-20&linkCode=ll1"
            SampleType.YOUTUBE ->
                "https://youtu.be/dQw4w9WgXcQ?si=7vO1v5X_8M9qPabc&feature=share&pp=ygUIcm9ja3JvbGw%3D"
            SampleType.MARKETING_UTM ->
                "https://techcrunch.com/2026/11/01/future-ai-chips/?utm_source=twitter&utm_medium=social&utm_campaign=fall2026_promo&utm_content=tech_breakdown&utm_term=ai_compute&gclid=Cj0KCQjwmICoBhC9ARIsAEkW64"
            SampleType.TWITTER_X ->
                "https://x.com/AndroidDev/status/1700000000000000000?s=20&t=abcdef1234567890&ref_src=twsrc%5Etfw"
        }
        processInputText(sample, isSharedIntent = false)
    }

    fun deleteHistoryItem(item: CleanedLinkEntity) {
        viewModelScope.launch {
            dao.deleteLink(item)
            _uiEvents.emit(UiEvent.ShowToast("Link removed from history"))
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            dao.clearAll()
            _uiEvents.emit(UiEvent.ShowToast("History cleared"))
        }
    }

    fun setAutoCopy(enabled: Boolean) = prefs.setAutoCopyOnShare(enabled)
    fun setAutoClose(enabled: Boolean) = prefs.setAutoCloseAfterReshare(enabled)
    fun setKeepAmazon(enabled: Boolean) {
        prefs.setKeepAmazonAffiliate(enabled)
        if (_inputText.value.isNotEmpty()) {
            processInputText(_inputText.value, _isFromShareIntent.value)
        }
    }
    fun setIncludeAmazonProductName(enabled: Boolean) {
        prefs.setIncludeAmazonProductName(enabled)
        if (_inputText.value.isNotEmpty()) {
            processInputText(_inputText.value, _isFromShareIntent.value)
        }
    }
    fun setStrictMode(enabled: Boolean) {
        prefs.setStrictMode(enabled)
        if (_inputText.value.isNotEmpty()) {
            processInputText(_inputText.value, _isFromShareIntent.value)
        }
    }
    fun setEnableFacebookWebViewExpansion(enabled: Boolean) {
        prefs.setEnableFacebookWebViewExpansion(enabled)
        if (_inputText.value.isNotEmpty()) {
            processInputText(_inputText.value, _isFromShareIntent.value)
        }
    }
    fun setOfflineOnlyMode(enabled: Boolean) {
        prefs.setOfflineOnlyMode(enabled)
        if (_inputText.value.isNotEmpty()) {
            processInputText(_inputText.value, _isFromShareIntent.value)
        }
    }

    fun setEnableGlitchrOverlay(enabled: Boolean) {
        prefs.setEnableGlitchrOverlay(enabled)
    }

    private fun emitGlitchrSuccessIfEarned(signal: GlitchrSuccessSignal?) {
        if (signal != null && enableGlitchrOverlay.value) {
            _glitchrSuccessSignals.tryEmit(signal)
        }
    }
}
