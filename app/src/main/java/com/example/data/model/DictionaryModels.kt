package com.example.data.model

enum class SearchScope(val key: String) {
    ALL("all"),
    OLD_UYGHUR("old_uyghur"),
    PHRASES("phrases"),
    TURKISH("turkish"),
    GERMAN("german")
}

enum class SearchMode(val key: String) {
    RELAXED("relaxed"),
    STRICT("strict")
}

enum class UiLanguage(val key: String, val isRtl: Boolean) {
    PERSIAN("fa", true),
    TURKISH("tr", false)
}

enum class ThemePreference(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark")
}

enum class MatchReason(val key: String) {
    EXACT_HEADWORD("display_exact"),
    EXACT_BASE("base_exact"),
    EDITORIAL_PARENS("editorial_expanded"),
    VARIANT("variant"),
    REDIRECT("redirect"),
    PREFIX("prefix"),
    PHRASE_ELEMENT("phrase_suffix"),
    RELAXED_ALIAS("relaxed_alias"),
    TURKISH_SENSE("tr_sense"),
    GERMAN_SENSE("de_sense"),
    ETYMOLOGY("etym"),
    NOTE("note"),
    BROWSE("browse")
}

data class DictionaryEntrySummary(
    val entryId: String,
    val parentId: String?,
    val parentDisplayForm: String?,
    val entryType: String,
    val displayForm: String,
    val baseForm: String,
    val homographNumber: Int?,
    val section: String,
    val sourceOrder: Int,
    val printedPageStart: Int,
    val printedPageEnd: Int,
    val pdfPageStart: Int,
    val pdfPageEnd: Int,
    val primaryGerman: String,
    val primaryTurkish: String,
    val redirectSummary: String?,
    val usageLabels: List<String>,
    val matchReason: MatchReason = MatchReason.BROWSE,
    val matchedText: String? = null,
    val matchedSenseOrder: Int? = null
) {
    val isSubentry: Boolean get() = entryType == "subentry" || entryType == "redirect_subentry"
    val isRedirect: Boolean get() = entryType == "redirect_main" || entryType == "redirect_subentry"

    val printedPageLabel: String
        get() = if (printedPageStart == printedPageEnd) "$printedPageStart" else "$printedPageStart–$printedPageEnd"

    val pdfPageLabel: String
        get() = if (pdfPageStart == pdfPageEnd) "$pdfPageStart" else "$pdfPageStart–$pdfPageEnd"
}

data class SenseRecord(
    val senseId: Long,
    val senseOrder: Int,
    val germanText: String,
    val turkishText: String,
    val notes: String,
    val rawSegment: String
)

data class VariantRecord(
    val variantForm: String,
    val variantType: String
)

data class ReferenceCandidate(
    val entryId: String,
    val displayForm: String,
    val printedPageStart: Int
)

data class ReferenceRecord(
    val refType: String,
    val targetRaw: String,
    val targetBase: String,
    val targetHomograph: Int?,
    val resolvedEntryId: String?,
    val resolutionStatus: String,
    val candidates: List<ReferenceCandidate> = emptyList()
)

data class SourceSpanRecord(
    val printedPage: Int,
    val pdfPage: Int,
    val colIndex: Int,
    val bboxJson: String,
    val textOrder: Int
)

data class DictionaryEntryDetail(
    val entryId: String,
    val parentId: String?,
    val parentEntry: DictionaryEntrySummary?,
    val entryType: String,
    val displayForm: String,
    val baseForm: String,
    val homographNumber: Int?,
    val section: String,
    val sourceOrder: Int,
    val printedPageStart: Int,
    val printedPageEnd: Int,
    val pdfPageStart: Int,
    val pdfPageEnd: Int,
    val originalText: String,
    val usageLabels: List<String>,
    val etymology: String,
    val notes: String,
    val extractionStatus: String,
    val ouScriptForm: String?,
    val ouScriptProvenance: String?,
    val senses: List<SenseRecord>,
    val variants: List<VariantRecord>,
    val references: List<ReferenceRecord>,
    val sourceSpans: List<SourceSpanRecord>,
    val subentries: List<DictionaryEntrySummary>
) {
    val isSubentry: Boolean get() = entryType == "subentry" || entryType == "redirect_subentry"
    val isRedirect: Boolean get() = entryType == "redirect_main" || entryType == "redirect_subentry"

    val printedPageLabel: String
        get() = if (printedPageStart == printedPageEnd) "$printedPageStart" else "$printedPageStart–$printedPageEnd"

    val pdfPageLabel: String
        get() = if (pdfPageStart == pdfPageEnd) "$pdfPageStart" else "$pdfPageStart–$pdfPageEnd"
}

data class AbbreviationRecord(
    val id: Int,
    val abbr: String,
    val expansion: String,
    val romanPage: String,
    val pdfPage: Int
)

data class SymbolRecord(
    val id: Int,
    val symbol: String,
    val explanation: String,
    val romanPage: String,
    val pdfPage: Int
)

data class SectionIndexItem(
    val letter: String,
    val firstPrintedPage: Int,
    val entryCount: Int
)

data class SourceMetadataInfo(
    val title: String,
    val author: String,
    val editor: String,
    val publisher: String,
    val year: String,
    val isbn: String,
    val doi: String,
    val licenseName: String,
    val licenseUrl: String,
    val copyrightHolder: String,
    val pdfSha256: String,
    val dataVersion: String,
    val verifiedPages: Int
)
