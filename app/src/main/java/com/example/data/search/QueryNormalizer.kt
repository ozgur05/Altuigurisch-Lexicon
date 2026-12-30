package com.example.data.search

import com.example.data.model.DictionaryEntryDetail
import java.text.Normalizer

object QueryNormalizer {
    private val EDITORIAL_PAREN_RE = Regex("""\(([a-zA-ZäöüıİčšžŋñÄÖÜČŠŽŊÑ]{1,3})\)""")
    private val BRACKET_RE = Regex("""[\[\]<>{}]""")
    private val MULTI_SPACE_RE = Regex("""\s+""")

    // Scholarly Old Uyghur alphabet in Wilkens (2021) printed order (Vorbemerkungen p. VI)
    val WILKENS_ALPHABET = listOf(
        "a", "ä", "b", "č", "d", "e", "f", "g", "h", "ı", "i", "j",
        "k", "l", "m", "n", "ñ", "ŋ", "o", "ö", "p", "q", "r", "s",
        "t", "u", "ü", "v", "w", "y", "z", "ž"
    )

    // Compact scholarly character bar derived directly from Wilkens (2021)
    val SCHOLARLY_KEYS = listOf("ä", "č", "š", "ž", "ŋ", "ñ", "ı", "ö", "ü", "-", "¹", "²", "³", "⁴")

    private val SINGLE_FOLD_MAP = mapOf(
        'ä' to "a", 'č' to "c", 'ç' to "c", 'š' to "s", 'ş' to "s",
        'ž' to "z", 'ŋ' to "n", 'ñ' to "n", 'ö' to "o", 'ü' to "u",
        'ğ' to "g", 'γ' to "g", 'ā' to "a", 'ī' to "i", 'ū' to "u",
        'ē' to "e", 'ō' to "o", 'ṛ' to "r", 'ṇ' to "n", 'ś' to "s",
        'ṣ' to "s", 'ṃ' to "m", 'ṁ' to "m", 'ḥ' to "h", 'ṅ' to "n",
        'ṭ' to "t", 'ḍ' to "d", '’' to "'", '‘' to "'", 'ʾ' to "", 'ʿ' to ""
    )

    private val DIGRAPH_FOLD_MAP = mapOf(
        'č' to "ch", 'ç' to "ch", 'š' to "sh", 'ş' to "sh",
        'ž' to "zh", 'ŋ' to "ng", 'ñ' to "ny", 'ä' to "e",
        'ö' to "o", 'ü' to "u", 'ğ' to "g",
        '’' to "'", '‘' to "'", 'ʾ' to "", 'ʿ' to ""
    )

    fun nfc(input: String): String = Normalizer.normalize(input, Normalizer.Form.NFC)

    /**
     * Strict Old Uyghur normalization:
     * - Canonically equivalent Unicode normalized to NFC
     * - Preserves ı != i, ä != a, č != c, š != s, ž != z, ŋ != n, ñ != n, ö != o, ü != u
     * - Preserves hyphens, brackets, asterisks, superscripts
     * - Maps Turkish capital İ -> i cleanly without dangling combining dot
     */
    fun strictLowerOu(input: String): String {
        val norm = nfc(input).replace("İ", "i")
        return nfc(norm.lowercase()).trim()
    }

    /**
     * Language-appropriate Turkish casing: İ -> i, I -> ı.
     */
    fun turkishLower(input: String): String {
        val norm = nfc(input).replace("İ", "i").replace("I", "ı")
        return nfc(norm.lowercase()).trim()
    }

    /**
     * Relaxed single-letter folding matching tools/build_sqlite.py fold_relaxed_single().
     */
    fun foldRelaxedSingle(input: String): String {
        var s = nfc(input)
        s = EDITORIAL_PAREN_RE.replace(s, "$1")
        s = BRACKET_RE.replace(s, "")
        s = s.replace("İ", "i").replace("I", "i").replace("ı", "i")
        s = s.lowercase().replace("ß", "ss")
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val mapped = SINGLE_FOLD_MAP[ch]
            if (mapped != null) {
                sb.append(mapped)
            } else {
                val nfd = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                for (dc in nfd) {
                    if (Character.getType(dc) != Character.NON_SPACING_MARK.toInt()) {
                        sb.append(dc)
                    }
                }
            }
        }
        return MULTI_SPACE_RE.replace(sb.toString(), " ").trim()
    }

    /**
     * Relaxed digraph folding (ch/sh/zh/ng/ny) for matching ASCII-typed scholarly digraphs.
     */
    fun foldRelaxedDigraph(input: String): String {
        var s = nfc(input)
        s = EDITORIAL_PAREN_RE.replace(s, "$1")
        s = BRACKET_RE.replace(s, "")
        s = s.replace("İ", "i").replace("I", "i").replace("ı", "i")
        s = s.lowercase().replace("ß", "ss")
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            val mapped = DIGRAPH_FOLD_MAP[ch]
            if (mapped != null) {
                sb.append(mapped)
            } else {
                val nfd = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                for (dc in nfd) {
                    if (Character.getType(dc) != Character.NON_SPACING_MARK.toInt()) {
                        sb.append(dc)
                    }
                }
            }
        }
        return MULTI_SPACE_RE.replace(sb.toString(), " ").trim()
    }

    /**
     * Convert user-typed ASCII digraphs like "zhungim", "ch", "sh", "ng" to single-letter
     * relaxed form so both "zunkim" and "zhunkim" match "žünkim" cleanly.
     */
    fun collapseTypedDigraphs(relaxed: String): String {
        return relaxed
            .replace("ch", "c")
            .replace("sh", "s")
            .replace("zh", "z")
            .replace("ng", "n")
            .replace("ny", "n")
    }

    /**
     * Compute exclusive upper bound string for SQLite B-tree prefix range scans
     * (`key >= prefix AND key < prefixUpperBound(prefix)`), immune to LIKE wildcards!
     */
    fun prefixUpperBound(prefix: String): String {
        if (prefix.isEmpty()) return "\uFFFF"
        val last = prefix.last()
        return if (last.code < 0xFFFF) {
            prefix.dropLast(1) + (last.code + 1).toChar()
        } else {
            prefix + "\uFFFF"
        }
    }

    /**
     * Escape literal %, _, and \ characters for SQLite LIKE ... ESCAPE '\'.
     */
    fun escapeLikeLiteral(input: String): String {
        val sb = StringBuilder(input.length + 8)
        for (ch in input) {
            if (ch == '\\' || ch == '%' || ch == '_') {
                sb.append('\\')
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    /**
     * Build a safe FTS4 MATCH expression where punctuation (-, ", (, ), *, :, ^) is
     * stripped from tokens rather than interpreted as FTS operators.
     * Returns null if query contains no alphanumeric/Unicode word characters.
     */
    fun buildSafeFtsQuery(column: String, normalizedQuery: String, prefixLast: Boolean = true): String? {
        val tokens = normalizedQuery
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        return tokens.mapIndexed { idx, tok ->
            val safe = tok.replace("\"", "")
            if (prefixLast && idx == tokens.lastIndex && safe.length >= 2) {
                "$column:$safe*"
            } else {
                "$column:$safe"
            }
        }.joinToString(" ")
    }

    /**
     * Format scholarly citation per user specification:
     * Wilkens, 2021, printed form (with homograph identifier when present),
     * parent entry for phrases, actual printed page or range, and DOI.
     * Private notes are NEVER included.
     */
    fun formatCitation(detail: DictionaryEntryDetail): String {
        val pagePart = if (detail.printedPageStart == detail.printedPageEnd) {
            "p. ${detail.printedPageStart}"
        } else {
            "pp. ${detail.printedPageStart}–${detail.printedPageEnd}"
        }
        val lemmaPart = if (detail.isSubentry && detail.parentEntry != null) {
            "${detail.displayForm} (s.v. ${detail.parentEntry.displayForm})"
        } else {
            detail.displayForm
        }
        return "Wilkens, Jens (2021). Handwörterbuch des Altuigurischen. Göttingen: Universitätsverlag Göttingen, s.v. $lemmaPart, $pagePart. https://doi.org/10.17875/gup2021-1590"
    }

    /**
     * Format clean copyable entry text (source text + page refs, strictly excluding private notes).
     */
    fun formatCopyableEntry(detail: DictionaryEntryDetail): String {
        val sb = StringBuilder()
        sb.append(detail.originalText)
        sb.append("\n[")
        if (detail.isSubentry && detail.parentEntry != null) {
            sb.append("s.v. ").append(detail.parentEntry.displayForm).append(" · ")
        }
        sb.append("Wilkens 2021, p. ").append(detail.printedPageLabel)
        sb.append(" / PDF p. ").append(detail.pdfPageLabel)
        sb.append("]")
        return sb.toString()
    }
}
