package com.example.model

/**
 * Canonical MIT-0 (MIT No Attribution) code license text and companion
 * AI-authorship / brand-reservation notice surfaced across the app UI.
 */
object LicenseInfo {
    const val SPDX_ID = "MIT-0"
    const val SHORT_NAME = "MIT No Attribution (MIT-0)"
    const val BADGE_LABEL = "[ MIT-0 · NO ATTRIBUTION ]"
    const val GITHUB_LICENSE_URL = "https://github.com/znep/znep-link-cleaner/blob/main/LICENSE"
    const val GITHUB_NOTICE_URL = "https://github.com/znep/znep-link-cleaner/blob/main/NOTICE"

    const val PLAIN_SUMMARY =
        "ZnepLinkCleaner's source code is released under the OSI-approved MIT No Attribution (MIT-0) license — a public-domain-style permissive license with no attribution requirement and an explicit AS-IS warranty and liability disclaimer."

    const val AI_AUTHORSHIP_NOTICE =
        "ZnepLinkCleaner is a vibe-coded proof of concept built iteratively through natural-language prompts. Because the copyright status of AI-generated code varies by jurisdiction and remains unsettled, MIT-0 applies to the fullest extent of any copyrightable human authorship, architecture, curation, or edits, while no copyright claim is asserted over purely AI-generated output. In all cases, the software is provided strictly \"AS IS\" without warranty or liability."

    const val BRAND_RESERVATION_NOTICE =
        "The MIT-0 code license does not grant trademark or brand rights to \"ZnepLinkCleaner\", the \"Zlc\" monogram/logo, \"znep.com\", \"linkcleaner.znep.com\", or \"com.znep.linkcleaner\", which remain reserved by Marc Slemko. Forks should use their own name, icon, and package ID, though truthful factual references (e.g. \"based on ZnepLinkCleaner\") are welcome."

    val VERBATIM_MIT_0_TEXT = """
        MIT No Attribution

        Copyright 2026 Marc Slemko

        Permission is hereby granted, free of charge, to any person obtaining a copy of this
        software and associated documentation files (the "Software"), to deal in the Software
        without restriction, including without limitation the rights to use, copy, modify,
        merge, publish, distribute, sublicense, and/or sell copies of the Software, and to
        permit persons to whom the Software is furnished to do so.

        THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
        INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A
        PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
        HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
        OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
        SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
    """.trimIndent()

    fun formattedClipboardText(): String = buildString {
        appendLine(VERBATIM_MIT_0_TEXT)
        appendLine()
        appendLine("---")
        appendLine("AI-AUTHORSHIP & COPYRIGHT STATUS:")
        appendLine(AI_AUTHORSHIP_NOTICE)
        appendLine()
        appendLine("TRADEMARK & BRAND RESERVATION:")
        append(BRAND_RESERVATION_NOTICE)
    }
}
