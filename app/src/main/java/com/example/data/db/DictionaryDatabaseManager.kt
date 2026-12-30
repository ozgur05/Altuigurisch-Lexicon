package com.example.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.example.data.model.AbbreviationRecord
import com.example.data.model.DictionaryEntryDetail
import com.example.data.model.DictionaryEntrySummary
import com.example.data.model.MatchReason
import com.example.data.model.ReferenceCandidate
import com.example.data.model.ReferenceRecord
import com.example.data.model.SearchMode
import com.example.data.model.SearchScope
import com.example.data.model.SectionIndexItem
import com.example.data.model.SenseRecord
import com.example.data.model.SourceMetadataInfo
import com.example.data.model.SourceSpanRecord
import com.example.data.model.SymbolRecord
import com.example.data.model.VariantRecord
import com.example.data.search.QueryNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

/**
 * Manages the bundled read-only SQLite dictionary database (`old_uyghur_dict.db`).
 * Strictly separate from the writable Room `user_data.db` so dictionary updates
 * never overwrite user favorites, history, or private notes.
 */
class DictionaryDatabaseManager(
    private val context: Context,
    private val overrideDbFile: File? = null
) {
    companion object {
        const val ASSET_GZ_NAME = "old_uyghur_dict.db.bin"
        const val DB_NAME = "old_uyghur_dict.db"
        const val EXPECTED_DATA_VERSION = "2021.1.0"
        private const val PREF_FILE = "dict_asset_version"
        private const val KEY_INSTALLED_VER = "installed_version"
    }

    private val initMutex = Mutex()
    @Volatile
    private var database: SQLiteDatabase? = null

    suspend fun ensureReady(): SQLiteDatabase {
        database?.let { if (it.isOpen) return it }
        return initMutex.withLock {
            database?.let { if (it.isOpen) return@withLock it }
            withContext(Dispatchers.IO) {
                val dbFile = overrideDbFile ?: installBundledDbIfNeeded()
                val opened = SQLiteDatabase.openDatabase(
                    dbFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY
                )
                database = opened
                opened
            }
        }
    }

    private fun installBundledDbIfNeeded(): File {
        val dbFile = context.getDatabasePath(DB_NAME)
        val prefs = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val installedVer = prefs.getString(KEY_INSTALLED_VER, null)

        if (dbFile.exists() && dbFile.length() > 1_000_000L && installedVer == EXPECTED_DATA_VERSION) {
            return dbFile
        }

        dbFile.parentFile?.mkdirs()
        val tmpFile = File(dbFile.parentFile, "$DB_NAME.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        context.assets.open(ASSET_GZ_NAME).use { rawIn ->
            GZIPInputStream(BufferedInputStream(rawIn, 65536)).use { gzIn ->
                BufferedOutputStream(FileOutputStream(tmpFile), 65536).use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val read = gzIn.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    out.flush()
                }
            }
        }

        if (dbFile.exists()) dbFile.delete()
        if (!tmpFile.renameTo(dbFile)) {
            tmpFile.copyTo(dbFile, overwrite = true)
            tmpFile.delete()
        }
        prefs.edit().putString(KEY_INSTALLED_VER, EXPECTED_DATA_VERSION).apply()
        return dbFile
    }

    fun close() {
        database?.close()
        database = null
    }

    suspend fun search(
        rawQuery: String,
        scope: SearchScope,
        mode: SearchMode,
        limit: Int = 30,
        offset: Int = 0
    ): List<DictionaryEntrySummary> = withContext(Dispatchers.IO) {
        val trimmed = QueryNormalizer.nfc(rawQuery).trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val db = ensureReady()
        val results = LinkedHashMap<String, DictionaryEntrySummary>()

        // 1. Old Uyghur / Phrase lookup via indexed search_keys
        if (scope == SearchScope.ALL || scope == SearchScope.OLD_UYGHUR || scope == SearchScope.PHRASES) {
            val phrasesOnly = (scope == SearchScope.PHRASES)
            val headwordHits = searchHeadwordsAndPhrases(db, trimmed, mode, phrasesOnly, limit + offset + 20)
            for (h in headwordHits) {
                results.putIfAbsent(h.entryId, h)
            }
        }

        // 2. Reverse lookup in Turkish and/or German definitions (and etymology/notes as lower priority)
        if (scope == SearchScope.ALL || scope == SearchScope.TURKISH || scope == SearchScope.GERMAN) {
            val reverseLangs = when (scope) {
                SearchScope.TURKISH -> listOf("tr", "note", "etym")
                SearchScope.GERMAN -> listOf("de", "note", "etym")
                else -> listOf("tr", "de", "etym", "note")
            }
            val remaining = (limit + offset + 10) - results.size
            if (remaining > 0 || scope != SearchScope.ALL) {
                val revLimit = if (scope == SearchScope.ALL) maxOf(remaining, 25) else (limit + offset + 10)
                val revHits = searchReverse(db, trimmed, mode, reverseLangs, revLimit)
                for (h in revHits) {
                    results.putIfAbsent(h.entryId, h)
                }
            }
        }

        results.values.drop(offset).take(limit)
    }

    private fun searchHeadwordsAndPhrases(
        db: SQLiteDatabase,
        rawQuery: String,
        mode: SearchMode,
        phrasesOnly: Boolean,
        maxRows: Int
    ): List<DictionaryEntrySummary> {
        val strictQ = QueryNormalizer.strictLowerOu(rawQuery)
        val relaxedSingle = QueryNormalizer.foldRelaxedSingle(rawQuery)
        val relaxedDigraph = QueryNormalizer.foldRelaxedDigraph(rawQuery)
        val relaxedCollapsed = QueryNormalizer.collapseTypedDigraphs(relaxedSingle)
        val typeFilter = if (phrasesOnly) {
            "AND e.entry_type IN ('subentry', 'redirect_subentry')"
        } else {
            ""
        }

        val collected = LinkedHashMap<String, DictionaryEntrySummary>()

        fun runKeyQuery(sql: String, args: Array<String>, forceReason: MatchReason? = null) {
            if (collected.size >= maxRows) return
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext() && collected.size < maxRows) {
                    val eid = c.getString(0)
                    if (collected.containsKey(eid)) continue
                    val keyKind = c.getString(14)
                    val matchedTxt = c.getString(15)
                    val entryType = c.getString(3)
                    val reason = forceReason ?: mapKeyKindToReason(keyKind, entryType)
                    collected[eid] = readSummaryFromCursor(c, reason, matchedTxt, null)
                }
            }
        }

        val baseSelect = """
            SELECT
                e.entry_id, e.parent_id, p.display_form, e.entry_type,
                e.display_form, e.base_form, e.homograph_number, e.section,
                e.source_order, e.printed_page_start, e.printed_page_end,
                e.pdf_page_start, e.pdf_page_end, e.usage_labels,
                sk.key_kind, sk.matched_text,
                (SELECT s.german_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                (SELECT s.turkish_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                (SELECT GROUP_CONCAT(r.target_raw, ' → ') FROM entry_references r WHERE r.entry_id = e.entry_id AND r.ref_type IN ('redirect', 'redirect_chain'))
            FROM search_keys sk
            JOIN entries e ON e.entry_id = sk.entry_id
            LEFT JOIN entries p ON p.entry_id = e.parent_id
        """.trimIndent()

        // Tier 1: Strict exact match (preserves ı/i, ä, č, š, ž, ŋ, ñ, hyphens, brackets, homograph numbers!)
        runKeyQuery(
            """
            $baseSelect
            WHERE sk.key_strict = ? $typeFilter
            ORDER BY sk.priority ASC, e.source_order ASC
            LIMIT ?
            """.trimIndent(),
            arrayOf(strictQ, maxRows.toString())
        )

        // Tier 2: Strict prefix match (fast B-tree range scan, safe with any punctuation!)
        if (collected.size < maxRows) {
            val upper = QueryNormalizer.prefixUpperBound(strictQ)
            runKeyQuery(
                """
                $baseSelect
                WHERE sk.key_strict > ? AND sk.key_strict < ? $typeFilter
                ORDER BY sk.priority ASC, LENGTH(sk.key_strict) ASC, e.source_order ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(strictQ, upper, (maxRows - collected.size + 10).toString()),
                forceReason = null
            )
        }

        // Tier 3 (Relaxed mode only): Relaxed exact + digraph aliases + relaxed prefix
        if (mode == SearchMode.RELAXED && collected.size < maxRows) {
            val relaxedVariants = linkedSetOf(relaxedSingle, relaxedDigraph, relaxedCollapsed)
                .filter { it.isNotEmpty() }

            for (rv in relaxedVariants) {
                if (collected.size >= maxRows) break
                runKeyQuery(
                    """
                    $baseSelect
                    WHERE sk.key_relaxed = ? $typeFilter
                    ORDER BY sk.priority ASC, e.source_order ASC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(rv, (maxRows - collected.size + 10).toString()),
                    forceReason = MatchReason.RELAXED_ALIAS
                )
            }

            if (collected.size < maxRows && relaxedSingle.isNotEmpty()) {
                val rUpper = QueryNormalizer.prefixUpperBound(relaxedSingle)
                runKeyQuery(
                    """
                    $baseSelect
                    WHERE sk.key_relaxed > ? AND sk.key_relaxed < ? $typeFilter
                    ORDER BY sk.priority ASC, LENGTH(sk.key_relaxed) ASC, e.source_order ASC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(relaxedSingle, rUpper, (maxRows - collected.size + 10).toString()),
                    forceReason = MatchReason.RELAXED_ALIAS
                )
            }

            if (collected.size < maxRows && relaxedCollapsed != relaxedSingle && relaxedCollapsed.isNotEmpty()) {
                val cUpper = QueryNormalizer.prefixUpperBound(relaxedCollapsed)
                runKeyQuery(
                    """
                    $baseSelect
                    WHERE sk.key_relaxed > ? AND sk.key_relaxed < ? $typeFilter
                    ORDER BY sk.priority ASC, LENGTH(sk.key_relaxed) ASC, e.source_order ASC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(relaxedCollapsed, cUpper, (maxRows - collected.size + 10).toString()),
                    forceReason = MatchReason.RELAXED_ALIAS
                )
            }
        }

        return collected.values.toList()
    }

    private fun searchReverse(
        db: SQLiteDatabase,
        rawQuery: String,
        mode: SearchMode,
        langScopes: List<String>,
        maxRows: Int
    ): List<DictionaryEntrySummary> {
        val collected = LinkedHashMap<String, DictionaryEntrySummary>()

        // Run per language scope in priority order so translations ALWAYS rank ahead of etymology/notes!
        for (lang in langScopes) {
            if (collected.size >= maxRows) break
            val isStrict = (mode == SearchMode.STRICT)
            val normQ = when {
                isStrict && lang == "tr" -> QueryNormalizer.turkishLower(rawQuery)
                isStrict -> QueryNormalizer.strictLowerOu(rawQuery)
                else -> QueryNormalizer.foldRelaxedSingle(rawQuery)
            }
            val ftsCol = if (isStrict) "text_strict" else "text_folded"
            val ftsExpr = QueryNormalizer.buildSafeFtsQuery(ftsCol, normQ, prefixLast = true)
            val reason = when (lang) {
                "tr" -> MatchReason.TURKISH_SENSE
                "de" -> MatchReason.GERMAN_SENSE
                "etym" -> MatchReason.ETYMOLOGY
                else -> MatchReason.NOTE
            }

            if (ftsExpr != null) {
                val sql = """
                    SELECT
                        e.entry_id, e.parent_id, p.display_form, e.entry_type,
                        e.display_form, e.base_form, e.homograph_number, e.section,
                        e.source_order, e.printed_page_start, e.printed_page_end,
                        e.pdf_page_start, e.pdf_page_end, e.usage_labels,
                        COALESCE(s.german_text, ''), COALESCE(s.turkish_text, ''),
                        COALESCE(s.sense_order, 0),
                        f.text_strict,
                        (SELECT GROUP_CONCAT(r.target_raw, ' → ') FROM entry_references r WHERE r.entry_id = e.entry_id AND r.ref_type IN ('redirect', 'redirect_chain'))
                    FROM reverse_fts f
                    JOIN entries e ON e.entry_id = f.entry_id
                    LEFT JOIN entries p ON p.entry_id = e.parent_id
                    LEFT JOIN senses s ON s.sense_id = f.sense_id
                    WHERE f.lang_scope = ? AND reverse_fts MATCH ?
                    ORDER BY
                        CASE WHEN f.$ftsCol = ? THEN 0
                             WHEN f.$ftsCol LIKE ? ESCAPE '\' THEN 1
                             ELSE 2 END,
                        LENGTH(f.$ftsCol) ASC,
                        e.source_order ASC
                    LIMIT ?
                """.trimIndent()
                val likeExactWord = "%${QueryNormalizer.escapeLikeLiteral(normQ)}%"
                db.rawQuery(
                    sql,
                    arrayOf(lang, ftsExpr, normQ, likeExactWord, (maxRows - collected.size + 15).toString())
                ).use { c ->
                    while (c.moveToNext() && collected.size < maxRows) {
                        val eid = c.getString(0)
                        if (collected.containsKey(eid)) continue
                        val deText = c.getString(14)
                        val trText = c.getString(15)
                        val senseOrd = c.getInt(16).takeIf { it > 0 }
                        val rawMatch = c.getString(17)
                        val snippet = when (lang) {
                            "tr" -> trText.ifBlank { rawMatch }
                            "de" -> deText.ifBlank { rawMatch }
                            else -> rawMatch
                        }
                        val entry = DictionaryEntrySummary(
                            entryId = eid,
                            parentId = c.getString(1),
                            parentDisplayForm = c.getString(2),
                            entryType = c.getString(3),
                            displayForm = c.getString(4),
                            baseForm = c.getString(5),
                            homographNumber = if (c.isNull(6)) null else c.getInt(6),
                            section = c.getString(7),
                            sourceOrder = c.getInt(8),
                            printedPageStart = c.getInt(9),
                            printedPageEnd = c.getInt(10),
                            pdfPageStart = c.getInt(11),
                            pdfPageEnd = c.getInt(12),
                            primaryGerman = deText,
                            primaryTurkish = trText,
                            redirectSummary = c.getString(18),
                            usageLabels = parseLabelsJson(c.getString(13)),
                            matchReason = reason,
                            matchedText = snippet,
                            matchedSenseOrder = senseOrd
                        )
                        collected[eid] = entry
                    }
                }
            }
        }
        return collected.values.toList()
    }

    suspend fun getEntryDetail(entryId: String): DictionaryEntryDetail? = withContext(Dispatchers.IO) {
        val db = ensureReady()
        var detail: DictionaryEntryDetail? = null

        db.rawQuery(
            """
            SELECT
                entry_id, parent_id, entry_type, display_form, base_form,
                homograph_number, section, source_order,
                printed_page_start, printed_page_end, pdf_page_start, pdf_page_end,
                original_text, usage_labels, etymology, notes, extraction_status,
                ou_script_form, ou_script_provenance
            FROM entries WHERE entry_id = ?
            """.trimIndent(),
            arrayOf(entryId)
        ).use { c ->
            if (!c.moveToFirst()) return@withContext null
            val parentId = c.getString(1)
            val parentEntry = parentId?.let { loadSummaryById(db, it) }
            val senses = loadSenses(db, entryId)
            val variants = loadVariants(db, entryId)
            val references = loadReferences(db, entryId)
            val spans = loadSpans(db, entryId)
            val subentries = loadSubentries(db, entryId)

            detail = DictionaryEntryDetail(
                entryId = c.getString(0),
                parentId = parentId,
                parentEntry = parentEntry,
                entryType = c.getString(2),
                displayForm = c.getString(3),
                baseForm = c.getString(4),
                homographNumber = if (c.isNull(5)) null else c.getInt(5),
                section = c.getString(6),
                sourceOrder = c.getInt(7),
                printedPageStart = c.getInt(8),
                printedPageEnd = c.getInt(9),
                pdfPageStart = c.getInt(10),
                pdfPageEnd = c.getInt(11),
                originalText = c.getString(12),
                usageLabels = parseLabelsJson(c.getString(13)),
                etymology = c.getString(14),
                notes = c.getString(15),
                extractionStatus = c.getString(16),
                ouScriptForm = c.getString(17),
                ouScriptProvenance = c.getString(18),
                senses = senses,
                variants = variants,
                references = references,
                sourceSpans = spans,
                subentries = subentries
            )
        }
        detail
    }

    suspend fun getEntriesByIds(entryIds: List<String>): List<DictionaryEntrySummary> = withContext(Dispatchers.IO) {
        if (entryIds.isEmpty()) return@withContext emptyList()
        val db = ensureReady()
        val out = mutableListOf<DictionaryEntrySummary>()
        for (eid in entryIds) {
            loadSummaryById(db, eid)?.let { out.add(it) }
        }
        out
    }

    suspend fun browseBySection(section: String, limit: Int = 50, offset: Int = 0): List<DictionaryEntrySummary> =
        withContext(Dispatchers.IO) {
            val db = ensureReady()
            val list = mutableListOf<DictionaryEntrySummary>()
            db.rawQuery(
                """
                SELECT
                    e.entry_id, e.parent_id, p.display_form, e.entry_type,
                    e.display_form, e.base_form, e.homograph_number, e.section,
                    e.source_order, e.printed_page_start, e.printed_page_end,
                    e.pdf_page_start, e.pdf_page_end, e.usage_labels,
                    'browse', e.display_form,
                    (SELECT s.german_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                    (SELECT s.turkish_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                    (SELECT GROUP_CONCAT(r.target_raw, ' → ') FROM entry_references r WHERE r.entry_id = e.entry_id AND r.ref_type IN ('redirect', 'redirect_chain'))
                FROM entries e
                LEFT JOIN entries p ON p.entry_id = e.parent_id
                WHERE e.section = ?
                ORDER BY e.source_order ASC
                LIMIT ? OFFSET ?
                """.trimIndent(),
                arrayOf(section, limit.toString(), offset.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    list.add(readSummaryFromCursor(c, MatchReason.BROWSE, null, null))
                }
            }
            list
        }

    suspend fun browseByPrintedPage(printedPage: Int): List<DictionaryEntrySummary> =
        withContext(Dispatchers.IO) {
            val db = ensureReady()
            val list = mutableListOf<DictionaryEntrySummary>()
            db.rawQuery(
                """
                SELECT
                    e.entry_id, e.parent_id, p.display_form, e.entry_type,
                    e.display_form, e.base_form, e.homograph_number, e.section,
                    e.source_order, e.printed_page_start, e.printed_page_end,
                    e.pdf_page_start, e.pdf_page_end, e.usage_labels,
                    'browse', e.display_form,
                    (SELECT s.german_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                    (SELECT s.turkish_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                    (SELECT GROUP_CONCAT(r.target_raw, ' → ') FROM entry_references r WHERE r.entry_id = e.entry_id AND r.ref_type IN ('redirect', 'redirect_chain'))
                FROM entries e
                LEFT JOIN entries p ON p.entry_id = e.parent_id
                WHERE e.printed_page_start <= ? AND e.printed_page_end >= ?
                ORDER BY e.source_order ASC
                """.trimIndent(),
                arrayOf(printedPage.toString(), printedPage.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    list.add(readSummaryFromCursor(c, MatchReason.BROWSE, null, null))
                }
            }
            list
        }

    suspend fun getSectionIndex(): List<SectionIndexItem> = withContext(Dispatchers.IO) {
        val db = ensureReady()
        val map = mutableMapOf<String, SectionIndexItem>()
        db.rawQuery(
            "SELECT section, MIN(printed_page_start), COUNT(*) FROM entries GROUP BY section",
            emptyArray()
        ).use { c ->
            while (c.moveToNext()) {
                val sec = c.getString(0)
                map[sec] = SectionIndexItem(sec, c.getInt(1), c.getInt(2))
            }
        }
        QueryNormalizer.WILKENS_ALPHABET.mapNotNull { map[it] }
    }

    suspend fun getPdfPageForPrintedPage(printedPage: Int): Int? = withContext(Dispatchers.IO) {
        val db = ensureReady()
        db.rawQuery(
            "SELECT pdf_page FROM page_map WHERE printed_page = ?",
            arrayOf(printedPage.toString())
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) else null
        }
    }

    suspend fun getAbbreviations(): List<AbbreviationRecord> = withContext(Dispatchers.IO) {
        val db = ensureReady()
        val list = mutableListOf<AbbreviationRecord>()
        db.rawQuery("SELECT id, abbr, expansion, roman_page, pdf_page FROM abbreviations ORDER BY id", emptyArray())
            .use { c ->
                while (c.moveToNext()) {
                    list.add(AbbreviationRecord(c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4)))
                }
            }
        list
    }

    suspend fun getSymbols(): List<SymbolRecord> = withContext(Dispatchers.IO) {
        val db = ensureReady()
        val list = mutableListOf<SymbolRecord>()
        db.rawQuery("SELECT id, symbol, explanation, roman_page, pdf_page FROM symbols ORDER BY id", emptyArray())
            .use { c ->
                while (c.moveToNext()) {
                    list.add(SymbolRecord(c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4)))
                }
            }
        list
    }

    suspend fun getSourceMetadata(): SourceMetadataInfo = withContext(Dispatchers.IO) {
        val db = ensureReady()
        val m = mutableMapOf<String, String>()
        db.rawQuery("SELECT key, value FROM source_metadata", emptyArray()).use { c ->
            while (c.moveToNext()) {
                m[c.getString(0)] = c.getString(1)
            }
        }
        SourceMetadataInfo(
            title = m["title"].orEmpty(),
            author = m["author"] ?: "Jens Wilkens",
            editor = m["editor"] ?: "Akademie der Wissenschaften zu Göttingen",
            publisher = m["publisher"] ?: "Universitätsverlag Göttingen",
            year = m["year"] ?: "2021",
            isbn = m["isbn"] ?: "978-3-86395-481-9",
            doi = m["doi"] ?: "https://doi.org/10.17875/gup2021-1590",
            licenseName = m["license_name"] ?: "CC BY-SA 4.0",
            licenseUrl = m["license_url"] ?: "https://creativecommons.org/licenses/by-sa/4.0/",
            copyrightHolder = m["copyright_holder"] ?: "© 2021 Universitätsverlag Göttingen",
            pdfSha256 = m["pdf_sha256"].orEmpty(),
            dataVersion = m["data_version"] ?: EXPECTED_DATA_VERSION,
            verifiedPages = m["verified_dictionary_pages"]?.toIntOrNull() ?: 929
        )
    }

    private fun loadSummaryById(db: SQLiteDatabase, entryId: String): DictionaryEntrySummary? {
        db.rawQuery(
            """
            SELECT
                e.entry_id, e.parent_id, p.display_form, e.entry_type,
                e.display_form, e.base_form, e.homograph_number, e.section,
                e.source_order, e.printed_page_start, e.printed_page_end,
                e.pdf_page_start, e.pdf_page_end, e.usage_labels,
                'browse', e.display_form,
                (SELECT s.german_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                (SELECT s.turkish_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                (SELECT GROUP_CONCAT(r.target_raw, ' → ') FROM entry_references r WHERE r.entry_id = e.entry_id AND r.ref_type IN ('redirect', 'redirect_chain'))
            FROM entries e
            LEFT JOIN entries p ON p.entry_id = e.parent_id
            WHERE e.entry_id = ?
            """.trimIndent(),
            arrayOf(entryId)
        ).use { c ->
            return if (c.moveToFirst()) readSummaryFromCursor(c, MatchReason.BROWSE, null, null) else null
        }
    }

    private fun loadSenses(db: SQLiteDatabase, entryId: String): List<SenseRecord> {
        val list = mutableListOf<SenseRecord>()
        db.rawQuery(
            "SELECT sense_id, sense_order, german_text, turkish_text, notes, raw_segment FROM senses WHERE entry_id = ? ORDER BY sense_order",
            arrayOf(entryId)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SenseRecord(
                        senseId = c.getLong(0),
                        senseOrder = c.getInt(1),
                        germanText = c.getString(2),
                        turkishText = c.getString(3),
                        notes = c.getString(4),
                        rawSegment = c.getString(5)
                    )
                )
            }
        }
        return list
    }

    private fun loadVariants(db: SQLiteDatabase, entryId: String): List<VariantRecord> {
        val list = mutableListOf<VariantRecord>()
        db.rawQuery(
            "SELECT variant_form, variant_type FROM variants WHERE entry_id = ?",
            arrayOf(entryId)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(VariantRecord(c.getString(0), c.getString(1)))
            }
        }
        return list
    }

    private fun loadReferences(db: SQLiteDatabase, entryId: String): List<ReferenceRecord> {
        val list = mutableListOf<ReferenceRecord>()
        db.rawQuery(
            """
            SELECT ref_type, target_raw, target_base, target_homograph,
                   resolved_entry_id, resolution_status, candidate_ids_json
            FROM entry_references WHERE entry_id = ?
            """.trimIndent(),
            arrayOf(entryId)
        ).use { c ->
            while (c.moveToNext()) {
                val candJson = c.getString(6)
                val candidates = mutableListOf<ReferenceCandidate>()
                if (!candJson.isNullOrBlank()) {
                    try {
                        val arr = JSONArray(candJson)
                        for (i in 0 until arr.length()) {
                            val cid = arr.getString(i)
                            loadCandidate(db, cid)?.let { candidates.add(it) }
                        }
                    } catch (_: Exception) {
                    }
                }
                list.add(
                    ReferenceRecord(
                        refType = c.getString(0),
                        targetRaw = c.getString(1),
                        targetBase = c.getString(2),
                        targetHomograph = if (c.isNull(3)) null else c.getInt(3),
                        resolvedEntryId = c.getString(4),
                        resolutionStatus = c.getString(5),
                        candidates = candidates
                    )
                )
            }
        }
        return list
    }

    private fun loadCandidate(db: SQLiteDatabase, entryId: String): ReferenceCandidate? {
        db.rawQuery(
            "SELECT entry_id, display_form, printed_page_start FROM entries WHERE entry_id = ?",
            arrayOf(entryId)
        ).use { c ->
            return if (c.moveToFirst()) ReferenceCandidate(c.getString(0), c.getString(1), c.getInt(2)) else null
        }
    }

    private fun loadSpans(db: SQLiteDatabase, entryId: String): List<SourceSpanRecord> {
        val list = mutableListOf<SourceSpanRecord>()
        db.rawQuery(
            "SELECT printed_page, pdf_page, col_index, bbox_json, text_order FROM source_spans WHERE entry_id = ? ORDER BY text_order",
            arrayOf(entryId)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(SourceSpanRecord(c.getInt(0), c.getInt(1), c.getInt(2), c.getString(3), c.getInt(4)))
            }
        }
        return list
    }

    private fun loadSubentries(db: SQLiteDatabase, parentId: String): List<DictionaryEntrySummary> {
        val list = mutableListOf<DictionaryEntrySummary>()
        db.rawQuery(
            """
            SELECT
                e.entry_id, e.parent_id, p.display_form, e.entry_type,
                e.display_form, e.base_form, e.homograph_number, e.section,
                e.source_order, e.printed_page_start, e.printed_page_end,
                e.pdf_page_start, e.pdf_page_end, e.usage_labels,
                'browse', e.display_form,
                (SELECT s.german_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                (SELECT s.turkish_text FROM senses s WHERE s.entry_id = e.entry_id ORDER BY s.sense_order LIMIT 1),
                (SELECT GROUP_CONCAT(r.target_raw, ' → ') FROM entry_references r WHERE r.entry_id = e.entry_id AND r.ref_type IN ('redirect', 'redirect_chain'))
            FROM entries e
            LEFT JOIN entries p ON p.entry_id = e.parent_id
            WHERE e.parent_id = ?
            ORDER BY e.source_order ASC
            """.trimIndent(),
            arrayOf(parentId)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(readSummaryFromCursor(c, MatchReason.BROWSE, null, null))
            }
        }
        return list
    }

    private fun readSummaryFromCursor(
        c: android.database.Cursor,
        reason: MatchReason,
        matchedText: String?,
        matchedSenseOrder: Int?
    ): DictionaryEntrySummary {
        return DictionaryEntrySummary(
            entryId = c.getString(0),
            parentId = c.getString(1),
            parentDisplayForm = c.getString(2),
            entryType = c.getString(3),
            displayForm = c.getString(4),
            baseForm = c.getString(5),
            homographNumber = if (c.isNull(6)) null else c.getInt(6),
            section = c.getString(7),
            sourceOrder = c.getInt(8),
            printedPageStart = c.getInt(9),
            printedPageEnd = c.getInt(10),
            pdfPageStart = c.getInt(11),
            pdfPageEnd = c.getInt(12),
            usageLabels = parseLabelsJson(c.getString(13)),
            primaryGerman = c.getString(16).orEmpty(),
            primaryTurkish = c.getString(17).orEmpty(),
            redirectSummary = c.getString(18),
            matchReason = reason,
            matchedText = matchedText,
            matchedSenseOrder = matchedSenseOrder
        )
    }

    private fun mapKeyKindToReason(keyKind: String, entryType: String): MatchReason {
        if (entryType == "redirect_main" || entryType == "redirect_subentry") {
            return when (keyKind) {
                "display_exact", "base_exact", "homograph_ascii" -> MatchReason.REDIRECT
                "phrase_suffix", "phrase_suffix_expanded", "phrase_suffix_digraph" -> MatchReason.PHRASE_ELEMENT
                else -> MatchReason.REDIRECT
            }
        }
        return when (keyKind) {
            "display_exact", "homograph_ascii" -> MatchReason.EXACT_HEADWORD
            "base_exact", "emended_bare" -> MatchReason.EXACT_BASE
            "editorial_expanded" -> MatchReason.EDITORIAL_PARENS
            "variant", "variant_editorial", "variant_digraph" -> MatchReason.VARIANT
            "phrase_suffix", "phrase_suffix_expanded", "phrase_suffix_digraph" -> MatchReason.PHRASE_ELEMENT
            "digraph_alias" -> MatchReason.RELAXED_ALIAS
            else -> MatchReason.PREFIX
        }
    }

    private fun parseLabelsJson(raw: String?): List<String> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
