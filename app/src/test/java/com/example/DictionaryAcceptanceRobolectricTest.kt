package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.DictionaryDatabaseManager
import com.example.data.model.MatchReason
import com.example.data.model.SearchMode
import com.example.data.model.SearchScope
import com.example.data.user.FavoriteEntity
import com.example.data.user.NoteEntity
import com.example.data.user.UserDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * End-to-end offline acceptance tests A–F running against the real prebuilt
 * Wilkens (2021) SQLite dictionary asset (`old_uyghur_dict.db.gz`) and a separate
 * writable Room `user_data.db`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DictionaryAcceptanceRobolectricTest {

    companion object {
        @Volatile
        private var cachedDbFile: File? = null
    }

    private lateinit var context: Context
    private lateinit var dbManager: DictionaryDatabaseManager

    @org.junit.Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        val file = cachedDbFile ?: run {
            val bootstrapManager = DictionaryDatabaseManager(context)
            bootstrapManager.ensureReady()
            bootstrapManager.close()
            val extracted = context.getDatabasePath(DictionaryDatabaseManager.DB_NAME)
            val cache = File.createTempFile("wilkens_test_cache_", ".db").apply {
                deleteOnExit()
            }
            extracted.copyTo(cache, overwrite = true)
            cachedDbFile = cache
            cache
        }
        dbManager = DictionaryDatabaseManager(context, overrideDbFile = file)
        dbManager.ensureReady()
        Unit
    }

    @org.junit.After
    fun tearDown() {
        if (::dbManager.isInitialized) {
            dbManager.close()
        }
    }

    @Test
    fun `test A - page 1 homographs 1a to 4a and verb stem a- redirect to 2ar-`() = runBlocking {
        val strictHits = dbManager.search("a", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 30)
        val exactDisplayForms = strictHits.map { it.displayForm }

        assertTrue("Expected ¹a in hits: $exactDisplayForms", exactDisplayForms.contains("¹a"))
        assertTrue("Expected ²a in hits: $exactDisplayForms", exactDisplayForms.contains("²a"))
        assertTrue("Expected ³a in hits: $exactDisplayForms", exactDisplayForms.contains("³a"))
        assertTrue("Expected ⁴a in hits: $exactDisplayForms", exactDisplayForms.contains("⁴a"))

        // ¹a must retain multiple ordered German-Turkish sense pairs on printed page 1 / PDF 17
        val a1Summary = strictHits.first { it.displayForm == "¹a" }
        assertEquals(1, a1Summary.printedPageStart)
        assertEquals(17, a1Summary.pdfPageStart)
        val a1Detail = dbManager.getEntryDetail(a1Summary.entryId)
        assertNotNull(a1Detail)
        assertTrue("Expected >=2 ordered senses for ¹a, got ${a1Detail!!.senses.size}", a1Detail.senses.size >= 2)
        assertTrue(a1Detail.senses.all { it.germanText.isNotBlank() && it.turkishText.isNotBlank() })

        // Verb stem a- must remain distinct and preserve numbered redirect → ²ar-
        val verbHits = dbManager.search("a-", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 15)
        val aVerb = verbHits.firstOrNull { it.displayForm == "a-" }
        assertNotNull("Expected verb stem a- distinct from nominal a", aVerb)
        val aVerbDetail = dbManager.getEntryDetail(aVerb!!.entryId)
        assertNotNull(aVerbDetail)
        val redirect = aVerbDetail!!.references.firstOrNull { it.refType == "redirect" }
        assertNotNull("Expected redirect on a-", redirect)
        assertEquals("²ar-", redirect!!.targetRaw)
        assertEquals(2, redirect.targetHomograph)
        assertEquals("resolved", redirect.resolutionStatus)
        assertNotNull("Expected resolved target entry_id for ²ar-", redirect.resolvedEntryId)

        val targetDetail = dbManager.getEntryDetail(redirect.resolvedEntryId!!)
        assertNotNull(targetDetail)
        assertEquals("²ar-", targetDetail!!.displayForm)
    }

    @Test
    fun `test B - reverse Turkish harf and German Buchstabe both retrieve 3a on page 1`() = runBlocking {
        val trHits = dbManager.search("harf", SearchScope.TURKISH, SearchMode.RELAXED, limit = 30)
        val a3FromTr = trHits.firstOrNull { it.displayForm == "³a" }
        assertNotNull("Turkish reverse search 'harf' must find ³a", a3FromTr)
        assertEquals(1, a3FromTr!!.printedPageStart)
        assertEquals(17, a3FromTr.pdfPageStart)
        assertEquals(MatchReason.TURKISH_SENSE, a3FromTr.matchReason)
        assertTrue(a3FromTr.primaryTurkish.lowercase().contains("harf"))

        val deHits = dbManager.search("Buchstabe", SearchScope.GERMAN, SearchMode.RELAXED, limit = 30)
        val a3FromDe = deHits.firstOrNull { it.displayForm == "³a" }
        assertNotNull("German reverse search 'Buchstabe' must find ³a", a3FromDe)
        assertEquals(1, a3FromDe!!.printedPageStart)
        assertEquals(17, a3FromDe.pdfPageStart)
        assertEquals(MatchReason.GERMAN_SENSE, a3FromDe.matchReason)
        assertTrue(a3FromDe.primaryGerman.lowercase().contains("buchstabe"))

        // Verify translation hits rank ahead of etymology/notes in reverse search
        val firstEtymIdx = trHits.indexOfFirst { it.matchReason == MatchReason.ETYMOLOGY || it.matchReason == MatchReason.NOTE }
        val lastSenseIdx = trHits.indexOfLast { it.matchReason == MatchReason.TURKISH_SENSE }
        if (firstEtymIdx != -1 && lastSenseIdx != -1) {
            assertTrue("Translation senses must rank ahead of etymology/notes", lastSenseIdx < firstEtymIdx)
        }
    }

    @Test
    fun `test C - phrase search bolok nom and relaxed editorial parentheses under 1iki`() = runBlocking {
        val phraseHits = dbManager.search("bölök nom", SearchScope.PHRASES, SearchMode.STRICT, limit = 30)
        val childStrict = phraseHits.firstOrNull { it.displayForm == "iki y(e)g(i)rmi bölök nom" }
        assertNotNull("Expected 'iki y(e)g(i)rmi bölök nom' for 'bölök nom'", childStrict)
        assertEquals(300, childStrict!!.printedPageStart)
        assertEquals(316, childStrict.pdfPageStart)
        assertEquals("¹iki", childStrict.parentDisplayForm)

        val childDetail = dbManager.getEntryDetail(childStrict.entryId)
        assertNotNull(childDetail)
        assertNotNull(childDetail!!.parentEntry)
        assertEquals("¹iki", childDetail.parentEntry!!.displayForm)
        assertEquals(298, childDetail.parentEntry!!.printedPageStart)
        assertEquals(314, childDetail.parentEntry!!.pdfPageStart)

        // Relaxed search without parentheses must find the exact same child with parentheses preserved!
        val relaxedHits = dbManager.search("iki yegirmi bölök nom", SearchScope.ALL, SearchMode.RELAXED, limit = 15)
        val childRelaxed = relaxedHits.firstOrNull { it.entryId == childStrict.entryId }
        assertNotNull("Relaxed query 'iki yegirmi bölök nom' must find same child entry", childRelaxed)
        assertEquals("iki y(e)g(i)rmi bölök nom", childRelaxed!!.displayForm)
    }

    @Test
    fun `test D - final page 929 entry zungim redirect to zunkim with obelus preserved`() = runBlocking {
        val strictHits = dbManager.search("žüŋim", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 10)
        val zungim = strictHits.firstOrNull { it.displayForm == "žüŋim" }
        assertNotNull("Expected final entry žüŋim on p.929", zungim)
        assertEquals(929, zungim!!.printedPageStart)
        assertEquals(945, zungim.pdfPageStart)
        assertTrue("Expected † marker in usageLabels", zungim.usageLabels.contains("†"))

        val detail = dbManager.getEntryDetail(zungim.entryId)!!
        assertTrue(detail.originalText.contains("†"))
        assertTrue(detail.originalText.contains("→"))
        val redirect = detail.references.firstOrNull { it.refType == "redirect" }
        assertNotNull(redirect)
        assertEquals("žünkim", redirect!!.targetRaw)
        assertEquals("resolved", redirect.resolutionStatus)
        assertNotNull(redirect.resolvedEntryId)

        val target = dbManager.getEntryDetail(redirect.resolvedEntryId!!)!!
        assertEquals("žünkim", target.displayForm)

        // Relaxed digraph search must find same entry without altering displayed scholarly form
        val relaxedHits = dbManager.search("zhungim", SearchScope.ALL, SearchMode.RELAXED, limit = 10)
        val relaxedMatch = relaxedHits.firstOrNull { it.entryId == zungim.entryId }
        assertNotNull("Relaxed 'zhungim' must match žüŋim", relaxedMatch)
        assertEquals("žüŋim", relaxedMatch!!.displayForm)
    }

    @Test
    fun `test E1 - real difficult entries cross-page non-Latin etymon and uncertain reading`() = runBlocking {
        // 1. Cross-page continuation: ¹ač spans printed pages 2–3 (PDF 18–19)
        val acHits = dbManager.search("¹ač", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 10)
        val ac1 = acHits.firstOrNull { it.displayForm == "¹ač" }
        assertNotNull("Expected ¹ač", ac1)
        assertEquals(2, ac1!!.printedPageStart)
        assertEquals(3, ac1.printedPageEnd)
        assertEquals(18, ac1.pdfPageStart)
        assertEquals(19, ac1.pdfPageEnd)

        // 2. Non-Latin etymon preserved cleanly: žünkim (< Chin. 絨錦 ...)
        val zunkimHits = dbManager.search("žünkim", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 5)
        val zunkim = dbManager.getEntryDetail(zunkimHits.first { it.displayForm == "žünkim" }.entryId)!!
        assertTrue("Expected Chinese characters 絨錦 in žünkim", zunkim.originalText.contains("絨錦"))

        // 3. Ambiguous / uncertain reading preserved cleanly: žilu (< Chin. (?))
        val ziluHits = dbManager.search("žilu", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 5)
        val zilu = dbManager.getEntryDetail(ziluHits.first { it.displayForm == "žilu" }.entryId)!!
        assertTrue("Expected (?) uncertainty marker preserved in žilu", zilu.originalText.contains("(?)"))
    }

    @Test
    fun `test E2 - synthetic test-only fixture handles unresolved ambiguous and cyclic redirects safely`() = runBlocking {
        // Strictly temporary test-only SQLite fixture (NEVER shipped in APK!)
        val fixtureFile = File.createTempFile("synthetic_redirect_fixture_", ".db")
        try {
            SQLiteDatabase.openOrCreateDatabase(fixtureFile, null).use { db ->
                db.execSQL("""
                    CREATE TABLE entries (
                        entry_id TEXT PRIMARY KEY, parent_id TEXT, entry_type TEXT NOT NULL,
                        display_form TEXT NOT NULL, base_form TEXT NOT NULL, homograph_number INTEGER,
                        section TEXT NOT NULL, source_order INTEGER NOT NULL,
                        printed_page_start INTEGER NOT NULL, printed_page_end INTEGER NOT NULL,
                        pdf_page_start INTEGER NOT NULL, pdf_page_end INTEGER NOT NULL,
                        original_text TEXT NOT NULL, usage_labels TEXT NOT NULL,
                        etymology TEXT NOT NULL, notes TEXT NOT NULL,
                        extraction_status TEXT NOT NULL, ou_script_form TEXT, ou_script_provenance TEXT
                    )
                """.trimIndent())
                db.execSQL("CREATE TABLE senses (sense_id INTEGER PRIMARY KEY, entry_id TEXT, sense_order INTEGER, german_text TEXT, turkish_text TEXT, notes TEXT, raw_segment TEXT)")
                db.execSQL("CREATE TABLE variants (variant_id INTEGER PRIMARY KEY, entry_id TEXT, variant_form TEXT, variant_type TEXT)")
                db.execSQL("CREATE TABLE entry_references (ref_id INTEGER PRIMARY KEY, entry_id TEXT, ref_type TEXT, target_raw TEXT, target_base TEXT, target_homograph INTEGER, resolved_entry_id TEXT, resolution_status TEXT, candidate_ids_json TEXT)")
                db.execSQL("CREATE TABLE source_spans (span_id INTEGER PRIMARY KEY, entry_id TEXT, printed_page INTEGER, pdf_page INTEGER, col_index INTEGER, bbox_json TEXT, text_order INTEGER)")

                db.execSQL("INSERT INTO entries VALUES ('syn_unres', NULL, 'redirect_main', 'synunres', 'synunres', NULL, 's', 1, 1, 1, 17, 17, 'synunres → nonexistent', '[]', '', '', 'review', NULL, NULL)")
                db.execSQL("INSERT INTO entry_references VALUES (1, 'syn_unres', 'redirect', 'nonexistent', 'nonexistent', NULL, NULL, 'unresolved', '[]')")

                db.execSQL("INSERT INTO entries VALUES ('syn_ambig', NULL, 'redirect_main', 'synambig', 'synambig', NULL, 's', 2, 1, 1, 17, 17, 'synambig → cand', '[]', '', '', 'ok', NULL, NULL)")
                db.execSQL("INSERT INTO entries VALUES ('cand_1', NULL, 'main', '¹cand', 'cand', 1, 'c', 3, 2, 2, 18, 18, '¹cand A | A', '[]', '', '', 'ok', NULL, NULL)")
                db.execSQL("INSERT INTO entries VALUES ('cand_2', NULL, 'main', '²cand', 'cand', 2, 'c', 4, 2, 2, 18, 18, '²cand B | B', '[]', '', '', 'ok', NULL, NULL)")
                db.execSQL("INSERT INTO entry_references VALUES (2, 'syn_ambig', 'redirect', 'cand', 'cand', NULL, NULL, 'ambiguous', '[\"cand_1\",\"cand_2\"]')")

                db.execSQL("INSERT INTO entries VALUES ('syn_cyc_a', NULL, 'redirect_main', 'cyca', 'cyca', NULL, 'c', 5, 3, 3, 19, 19, 'cyca → cycb', '[]', '', '', 'review', NULL, NULL)")
                db.execSQL("INSERT INTO entry_references VALUES (3, 'syn_cyc_a', 'redirect', 'cycb', 'cycb', NULL, 'syn_cyc_a', 'cyclic', '[]')")
            }

            val fixtureManager = DictionaryDatabaseManager(context, overrideDbFile = fixtureFile)
            try {
                val unres = fixtureManager.getEntryDetail("syn_unres")!!
                assertEquals("unresolved", unres.references.single().resolutionStatus)
                assertNull(unres.references.single().resolvedEntryId)

                val ambig = fixtureManager.getEntryDetail("syn_ambig")!!
                assertEquals("ambiguous", ambig.references.single().resolutionStatus)
                assertEquals(2, ambig.references.single().candidates.size)
                assertEquals(listOf("¹cand", "²cand"), ambig.references.single().candidates.map { it.displayForm })

                val cyc = fixtureManager.getEntryDetail("syn_cyc_a")!!
                assertEquals("cyclic", cyc.references.single().resolutionStatus)
            } finally {
                fixtureManager.close()
            }
        } finally {
            fixtureFile.delete()
        }
    }

    @Test
    fun `test F - punctuation safety zero results large entry page map metadata and user DB survival`() = runBlocking {
        // 1. Punctuation safety & zero results
        for (q in listOf("-", "\"", "(", ")", "*", "---", "()", "a-", "xyzzy_no_such_ou_word_999")) {
            val res = dbManager.search(q, SearchScope.ALL, SearchMode.RELAXED, limit = 15)
            assertNotNull(res)
        }
        assertTrue(dbManager.search("xyzzy_no_such_ou_word_999", SearchScope.ALL, SearchMode.RELAXED).isEmpty())

        // 2. Turkish casing in reverse search
        val upperTr = dbManager.search("HARF", SearchScope.TURKISH, SearchMode.RELAXED, limit = 30)
        assertTrue("Uppercase Turkish HARF must match ³a", upperTr.any { it.displayForm == "³a" })

        // 3. Large entry (¹iki) loads cleanly with many subentries
        val ikiSummary = dbManager.search("¹iki", SearchScope.OLD_UYGHUR, SearchMode.STRICT, limit = 5)
            .first { it.displayForm == "¹iki" }
        val ikiDetail = dbManager.getEntryDetail(ikiSummary.entryId)!!
        assertTrue("Expected large subentry count for ¹iki, got ${ikiDetail.subentries.size}", ikiDetail.subentries.size >= 40)

        // 4. Page map & front-matter reference accuracy
        assertEquals(17, dbManager.getPdfPageForPrintedPage(1))
        assertEquals(316, dbManager.getPdfPageForPrintedPage(300))
        assertEquals(945, dbManager.getPdfPageForPrintedPage(929))
        assertEquals(119, dbManager.getAbbreviations().size)
        assertEquals(14, dbManager.getSymbols().size)
        val meta = dbManager.getSourceMetadata()
        assertEquals("978-3-86395-481-9", meta.isbn)
        assertEquals("https://doi.org/10.17875/gup2021-1590", meta.doi)
        assertEquals("CC BY-SA 4.0", meta.licenseName)

        // 5. User data (favorites & private notes) in separate Room DB survives dictionary DB replacement!
        val userDb = Room.databaseBuilder(context, UserDatabase::class.java, "user_data_persistence_test.db")
            .allowMainThreadQueries()
            .build()
        try {
            val dao = userDb.userDataDao()
            dao.upsertFavorite(FavoriteEntity(ikiSummary.entryId, ikiSummary.displayForm, ikiSummary.printedPageStart))
            dao.upsertNote(NoteEntity(ikiSummary.entryId, ikiSummary.displayForm, "یادداشت شخصی تستی"))

            // Simulate replacing the read-only dictionary DB file on disk via real asset extraction
            val installedDictFile = context.getDatabasePath(DictionaryDatabaseManager.DB_NAME)
            if (installedDictFile.exists()) installedDictFile.delete()
            context.getSharedPreferences("dict_asset_version", Context.MODE_PRIVATE).edit().clear().apply()

            val freshAssetManager = DictionaryDatabaseManager(context)
            try {
                freshAssetManager.ensureReady()
                assertTrue("Re-extracted dictionary DB must exist", installedDictFile.exists())

                // Verify user favorites & notes survived intact and still resolve to ¹iki!
                val favs = dao.observeFavorites().first()
                val savedNote = dao.observeNote(ikiSummary.entryId).first()
                assertEquals(1, favs.size)
                assertEquals(ikiSummary.entryId, favs.first().entryId)
                assertEquals("یادداشت شخصی تستی", savedNote?.noteText)

                val resolvedAfterRebuild = freshAssetManager.getEntryDetail(favs.first().entryId)
                assertNotNull(resolvedAfterRebuild)
                assertEquals("¹iki", resolvedAfterRebuild!!.displayForm)
            } finally {
                freshAssetManager.close()
            }
        } finally {
            userDb.close()
            context.deleteDatabase("user_data_persistence_test.db")
        }

        // 6. Warm p95 search latency measurement (Host JVM / Robolectric — NOT Galaxy A26 hardware)
        val benchQueries = listOf(
            Triple("a", SearchScope.OLD_UYGHUR, SearchMode.STRICT),
            Triple("a-", SearchScope.OLD_UYGHUR, SearchMode.STRICT),
            Triple("¹iki", SearchScope.OLD_UYGHUR, SearchMode.STRICT),
            Triple("bölök nom", SearchScope.PHRASES, SearchMode.STRICT),
            Triple("iki yegirmi bölök nom", SearchScope.ALL, SearchMode.RELAXED),
            Triple("žüŋim", SearchScope.OLD_UYGHUR, SearchMode.STRICT),
            Triple("zhungim", SearchScope.ALL, SearchMode.RELAXED),
            Triple("harf", SearchScope.TURKISH, SearchMode.RELAXED),
            Triple("Buchstabe", SearchScope.GERMAN, SearchMode.RELAXED),
            Triple("nom", SearchScope.OLD_UYGHUR, SearchMode.RELAXED),
            Triple("tängri", SearchScope.OLD_UYGHUR, SearchMode.STRICT),
            Triple("tangri", SearchScope.OLD_UYGHUR, SearchMode.RELAXED),
            Triple("su", SearchScope.TURKISH, SearchMode.RELAXED),
            Triple("Wasser", SearchScope.GERMAN, SearchMode.RELAXED),
            Triple("kün", SearchScope.ALL, SearchMode.RELAXED),
            Triple("burxan", SearchScope.ALL, SearchMode.RELAXED),
            Triple("čıŋ", SearchScope.OLD_UYGHUR, SearchMode.STRICT),
            Triple("xing", SearchScope.ALL, SearchMode.RELAXED),
            Triple("küč", SearchScope.OLD_UYGHUR, SearchMode.RELAXED),
            Triple("bilig", SearchScope.ALL, SearchMode.RELAXED)
        )
        // Warmup
        dbManager.search("iki", SearchScope.ALL, SearchMode.RELAXED, limit = 30)
        val timesMs = benchQueries.map { (q, scope, mode) ->
            val t0 = System.nanoTime()
            dbManager.search(q, scope, mode, limit = 30)
            (System.nanoTime() - t0) / 1_000_000.0
        }.sorted()
        val p50 = timesMs[timesMs.size / 2]
        val p95 = timesMs[(timesMs.size * 0.95).toInt().coerceAtMost(timesMs.lastIndex)]
        println("ROBOLECTRIC_JVM_WARM_LATENCY_MS: n=${timesMs.size} p50=${"%.2f".format(p50)} p95=${"%.2f".format(p95)} max=${"%.2f".format(timesMs.last())}")
        assertTrue("Warm search p95 on host JVM should stay reasonable (< 2000ms), was $p95", p95 < 2000.0)
    }
}
