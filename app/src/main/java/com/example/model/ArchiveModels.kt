package com.example.model

enum class AccessRestrictionType {
    NONE,
    PAYWALL,
    REGION_LOCKED,
    ACCESS_BLOCKED,
    REGISTRATION_WALL
}

enum class DetectionConfidence {
    HIGH,
    MEDIUM,
    OFFLINE_LIKELY
}

data class AccessAssessment(
    val targetUrl: String,
    val restrictionType: AccessRestrictionType = AccessRestrictionType.NONE,
    val confidence: DetectionConfidence = DetectionConfidence.OFFLINE_LIKELY,
    val signals: List<String> = emptyList(),
    val detectedTitle: String? = null,
    val detectedAuthors: List<String> = emptyList(),
    val detectedPublisherName: String? = null,
    val detectedLeadText: String? = null,
    val detectedPublishedDate: String? = null,
    val isChecking: Boolean = false,
    val wasOfflineOnly: Boolean = false,
    val giftPublisherName: String? = null,
    val alreadyHasGiftToken: Boolean = false,
    val detectedGiftParam: String? = null
) {
    val isRestricted: Boolean
        get() = restrictionType != AccessRestrictionType.NONE

    val supportsGiftLinks: Boolean
        get() = !giftPublisherName.isNullOrBlank()

    val bannerBadgeLabel: String
        get() = when (restrictionType) {
            AccessRestrictionType.PAYWALL ->
                if (confidence == DetectionConfidence.OFFLINE_LIKELY) "[ LIKELY PAYWALLED ]" else "[ PAYWALL DETECTED ]"
            AccessRestrictionType.REGION_LOCKED -> "[ REGION LOCKED ]"
            AccessRestrictionType.ACCESS_BLOCKED -> "[ ACCESS BLOCKED ]"
            AccessRestrictionType.REGISTRATION_WALL -> "[ REGISTRATION WALL ]"
            AccessRestrictionType.NONE -> "[ ACCESS CHECKED ]"
        }

    val compactHudBadgeLabel: String
        get() = when (restrictionType) {
            AccessRestrictionType.PAYWALL -> "[ PAYWALLED ]"
            AccessRestrictionType.REGION_LOCKED -> "[ REGION LOCKED ]"
            AccessRestrictionType.ACCESS_BLOCKED -> "[ BLOCKED ]"
            AccessRestrictionType.REGISTRATION_WALL -> "[ SIGN-IN WALL ]"
            AccessRestrictionType.NONE -> ""
        }

    val clipboardRestrictionLabel: String
        get() = when (restrictionType) {
            AccessRestrictionType.PAYWALL -> "Paywalled"
            AccessRestrictionType.REGION_LOCKED -> "Region-Locked"
            AccessRestrictionType.ACCESS_BLOCKED -> "Blocked"
            AccessRestrictionType.REGISTRATION_WALL -> "Registration-Gated"
            AccessRestrictionType.NONE -> "Paywalled"
        }
}

enum class ArchiveProvider(
    val trustRank: Int,
    val displayName: String,
    val trustTierLabel: String,
    val providerDomain: String
) {
    WAYBACK_MACHINE(
        trustRank = 1,
        displayName = "Wayback Machine",
        trustTierLabel = "Tier 1 · Institutional Non-Profit",
        providerDomain = "web.archive.org"
    ),
    PERMA_CC(
        trustRank = 2,
        displayName = "Perma.cc",
        trustTierLabel = "Tier 1 · Harvard Law Library",
        providerDomain = "perma.cc"
    ),
    ARCHIVE_TODAY(
        trustRank = 3,
        displayName = "Archive.today",
        trustTierLabel = "Tier 2 · Independent Snapshot",
        providerDomain = "archive.today"
    ),
    GHOSTARCHIVE(
        trustRank = 4,
        displayName = "Ghostarchive",
        trustTierLabel = "Tier 3 · Community Archive",
        providerDomain = "ghostarchive.org"
    )
}

enum class ArchiveValidationStatus {
    CHECKING,
    VERIFIED_FULL_ARTICLE,
    SNAPSHOT_PARTIAL_OR_PAYWALLED,
    SNAPSHOT_UNVERIFIED,
    UNVALIDATED_CAPTCHA_OR_LOOKUP,
    NOT_ARCHIVED,
    ERROR
}

data class ArchiveCheckDetails(
    val queriedUrl: String,
    val alternateQueryStrippedUrl: String? = null,
    val durationMs: Long = 0L,
    val httpStatusCode: Int? = null,
    val htmlBytesRead: Int = 0,
    val wasHtmlTruncated: Boolean = false,
    val editorialParagraphCount: Int = 0,
    val editorialWordCount: Int = 0,
    val detectedFlags: List<String> = emptyList(),
    val decisionSummary: String = "",
    val traceEntries: List<com.example.cleaner.NetworkTraceEntry> = emptyList()
)

data class ArchiveCandidate(
    val provider: ArchiveProvider,
    val archiveUrl: String,
    val validationStatus: ArchiveValidationStatus,
    val capturedAtDisplay: String? = null,
    val estimatedWordCount: Int? = null,
    val extractedTitle: String? = null,
    val statusDetail: String = "",
    val shortStatusLabel: String = "",
    val checkDetails: ArchiveCheckDetails? = null,
    val isDirectLookupFallback: Boolean = false
) {
    /**
     * True when the archived copy exists, was inspected, and proved to still be behind a paywall
     * or missing real editorial body text. Demoted to the muted footer labeled "Paywalled Snapshot".
     */
    val isPaywalledSnapshot: Boolean
        get() = validationStatus == ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED

    /**
     * Actionable candidates shown in the primary trust-ordered list.
     * Confirmed paywalled snapshots are demoted to the muted footer so viable options stay prominent.
     */
    val isActionable: Boolean
        get() = validationStatus == ArchiveValidationStatus.CHECKING ||
            validationStatus == ArchiveValidationStatus.VERIFIED_FULL_ARTICLE ||
            validationStatus == ArchiveValidationStatus.SNAPSHOT_UNVERIFIED ||
            validationStatus == ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP

    /**
     * Concise, provider-specific status label used on clickable status links for quick debugging.
     */
    val displayShortStatus: String
        get() = shortStatusLabel.ifBlank {
            when (validationStatus) {
                ArchiveValidationStatus.CHECKING -> "CHECKING..."
                ArchiveValidationStatus.VERIFIED_FULL_ARTICLE -> "VERIFIED FULL"
                ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED -> "PAYWALLED"
                ArchiveValidationStatus.SNAPSHOT_UNVERIFIED -> "UNVERIFIED"
                ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP -> "DIRECT LOOKUP"
                ArchiveValidationStatus.NOT_ARCHIVED -> "NOT ARCHIVED"
                ArchiveValidationStatus.ERROR -> "ERROR"
            }
        }
}

sealed class ArchiveLookupState {
    data object Idle : ArchiveLookupState()
    data class Searching(
        val targetUrl: String,
        val candidates: List<ArchiveCandidate>
    ) : ArchiveLookupState()
    data class Completed(
        val targetUrl: String,
        val candidates: List<ArchiveCandidate>
    ) : ArchiveLookupState()
}
