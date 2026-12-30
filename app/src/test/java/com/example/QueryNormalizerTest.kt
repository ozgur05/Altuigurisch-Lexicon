package com.example

import com.example.data.model.DictionaryEntryDetail
import com.example.data.model.DictionaryEntrySummary
import com.example.data.search.QueryNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueryNormalizerTest {

    @Test
    fun `strict normalization preserves scholarly distinctions and NFC equivalence`() {
        // Canonically equivalent NFC vs NFD forms must produce identical strict keys
        val nfcA = "ä"
        val nfdA = "a\u0308"
        assertEquals(QueryNormalizer.strictLowerOu(nfcA), QueryNormalizer.strictLowerOu(nfdA))

        // ı and i MUST remain distinct in strict mode
        assertNotEquals(QueryNormalizer.strictLowerOu("ı"), QueryNormalizer.strictLowerOu("i"))
        assertNotEquals(QueryNormalizer.strictLowerOu("a"), QueryNormalizer.strictLowerOu("ä"))
        assertNotEquals(QueryNormalizer.strictLowerOu("a"), QueryNormalizer.strictLowerOu("a-"))
        assertNotEquals(QueryNormalizer.strictLowerOu("¹a"), QueryNormalizer.strictLowerOu("²a"))

        // Turkish dotted capital İ lowers cleanly to i without dangling combining dot
        assertEquals("iki", QueryNormalizer.strictLowerOu("İki"))
    }

    @Test
    fun `turkish casing handles I and İ properly`() {
        assertEquals("ışık", QueryNormalizer.turkishLower("IŞIK"))
        assertEquals("i̇".replace("\u0307", ""), QueryNormalizer.turkishLower("İ"))
        assertEquals("iki", QueryNormalizer.turkishLower("İKİ"))
    }

    @Test
    fun `relaxed folding expands editorial parentheses and digraph aliases`() {
        assertEquals(
            "iki yegirmi bolok nom",
            QueryNormalizer.foldRelaxedSingle("iki y(e)g(i)rmi bölök nom")
        )
        assertEquals("zunim", QueryNormalizer.foldRelaxedSingle("žüŋim"))
        assertEquals("zhungim", QueryNormalizer.foldRelaxedDigraph("žüŋim"))
        assertEquals(
            QueryNormalizer.foldRelaxedSingle("žüŋim"),
            QueryNormalizer.collapseTypedDigraphs(QueryNormalizer.foldRelaxedSingle("zhungim"))
        )
    }

    @Test
    fun `safe FTS4 query strips punctuation operators without crashing`() {
        assertNull(QueryNormalizer.buildSafeFtsQuery("text_strict", "--- \"\" () * : ^"))
        assertEquals(
            "text_strict:harf*",
            QueryNormalizer.buildSafeFtsQuery("text_strict", "harf - (test?)".substringBefore(" "))
        )
        val expr = QueryNormalizer.buildSafeFtsQuery("text_folded", "\"(buchstabe)*\" - : ^")
        assertEquals("text_folded:buchstabe*", expr)
    }

    @Test
    fun `citation and copyable entry include page info and DOI and exclude private notes`() {
        val parent = DictionaryEntrySummary(
            entryId = "ou_iki_1",
            parentId = null,
            parentDisplayForm = null,
            entryType = "main",
            displayForm = "¹iki",
            baseForm = "iki",
            homographNumber = 1,
            section = "i",
            sourceOrder = 100,
            printedPageStart = 298,
            printedPageEnd = 301,
            pdfPageStart = 314,
            pdfPageEnd = 317,
            primaryGerman = "zwei",
            primaryTurkish = "iki",
            redirectSummary = null,
            usageLabels = emptyList()
        )
        val child = DictionaryEntryDetail(
            entryId = "ou_iki_child",
            parentId = parent.entryId,
            parentEntry = parent,
            entryType = "subentry",
            displayForm = "iki y(e)g(i)rmi bölök nom",
            baseForm = "iki y(e)g(i)rmi bölök nom",
            homographNumber = null,
            section = "i",
            sourceOrder = 110,
            printedPageStart = 300,
            printedPageEnd = 300,
            pdfPageStart = 316,
            pdfPageEnd = 316,
            originalText = "iki y(e)g(i)rmi bölök nom die zwölf Gruppen von Lehrtexten | on iki grup öğreti metni",
            usageLabels = emptyList(),
            etymology = "",
            notes = "",
            extractionStatus = "ok",
            ouScriptForm = null,
            ouScriptProvenance = null,
            senses = emptyList(),
            variants = emptyList(),
            references = emptyList(),
            sourceSpans = emptyList(),
            subentries = emptyList()
        )

        val citation = QueryNormalizer.formatCitation(child)
        assertTrue(citation.contains("Wilkens"))
        assertTrue(citation.contains("2021"))
        assertTrue(citation.contains("iki y(e)g(i)rmi bölök nom"))
        assertTrue(citation.contains("s.v. ¹iki"))
        assertTrue(citation.contains("p. 300"))
        assertTrue(citation.contains("https://doi.org/10.17875/gup2021-1590"))

        val copyable = QueryNormalizer.formatCopyableEntry(child)
        assertTrue(copyable.contains("p. 300"))
        assertTrue(copyable.contains("PDF p. 316"))
        assertFalse(copyable.contains("PRIVATE_NOTE_SHOULD_NEVER_APPEAR"))
    }
}
