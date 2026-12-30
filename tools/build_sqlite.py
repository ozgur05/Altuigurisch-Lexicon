#!/usr/bin/env python3
"""
Layer 3: Build the prebuilt, indexed, offline SQLite dictionary database
for Android (API 24..37+) and validate foreign keys, SQLite integrity,
and Acceptance Criteria A, B, C, D, E.
"""

import hashlib
import json
import os
import re
import shutil
import sqlite3
import sys
import unicodedata

DATA_VERSION = "2021.1.0"

SUP_TO_ASCII = str.maketrans("⁰¹²³⁴⁵⁶⁷⁸⁹", "0123456789")
# Editorial parentheses inside headwords/phrases: e.g. y(e)g(i)rmi, (a)b, atl(ı)g, lakšan(a)vipak.
# Only strip parentheses around 1-3 short orthographic letters (NOT explanatory words like '(Wort)' or '(m)').
EDITORIAL_PAREN_RE = re.compile(r"\(([a-zA-ZäöüıİčšžŋñÄÖÜČŠŽŊÑ]{1,3})\)")
BRACKET_STRIP_RE = re.compile(r"[\[\]<>\{\}]")


def nfc(s: str) -> str:
    return unicodedata.normalize("NFC", s)


def strict_lower_ou(s: str) -> str:
    """
    Scholarly Old Uyghur strict lowercase:
    - NFC normalized
    - Preserves ı != i, ä != a, č != c, š != s, ž != z, ŋ != n, ñ != n, ö != o, ü != u
    - Preserves hyphens, brackets, asterisks, superscripts
    - Maps Turkish 'İ' cleanly to 'i' without dangling combining dot
    """
    s = nfc(s).replace("İ", "i")
    return nfc(s.lower()).strip()


def turkish_lower(s: str) -> str:
    """Language-appropriate Turkish lowercase: İ -> i, I -> ı."""
    s = nfc(s).replace("İ", "i").replace("I", "ı")
    return nfc(s.lower()).strip()


def fold_relaxed_single(s: str) -> str:
    """
    Relaxed ASCII folding (single-letter mapping):
    č->c, š->s, ž->z, ŋ->n, ñ->n, ä->a, ı->i, ö->o, ü->u, ğ->g, ş->s, ç->c, ß->ss,
    plus strips editorial parens/brackets and combining diacritics.
    """
    s = nfc(s)
    s = EDITORIAL_PAREN_RE.sub(r"\1", s)
    s = BRACKET_STRIP_RE.sub("", s)
    s = s.replace("İ", "i").replace("I", "i").replace("ı", "i")
    s = s.lower()
    s = s.replace("ß", "ss")
    rep = {
        "ä": "a", "č": "c", "ç": "c", "š": "s", "ş": "s",
        "ž": "z", "ŋ": "n", "ñ": "n", "ö": "o", "ü": "u",
        "ğ": "g", "γ": "g", "ā": "a", "ī": "i", "ū": "u",
        "ē": "e", "ō": "o", "ṛ": "r", "ṇ": "n", "ś": "s",
        "ṣ": "s", "ṃ": "m", "ṁ": "m", "ḥ": "h", "ṅ": "n",
        "ṭ": "t", "ḍ": "d", "’": "'", "‘": "'", "ʾ": "", "ʿ": "",
    }
    out = []
    for ch in s:
        if ch in rep:
            out.append(rep[ch])
        else:
            # Strip remaining combining marks via NFD
            decomp = unicodedata.normalize("NFD", ch)
            for dc in decomp:
                if not unicodedata.combining(dc):
                    out.append(dc)
    res = "".join(out)
    res = re.sub(r"\s+", " ", res).strip()
    return res


def fold_relaxed_digraph(s: str) -> str:
    """
    Relaxed digraph alias folding:
    č->ch, š->sh, ž->zh, ŋ->ng, ñ->ny, ä->e (and standard folding for other chars).
    """
    s = nfc(s)
    s = EDITORIAL_PAREN_RE.sub(r"\1", s)
    s = BRACKET_STRIP_RE.sub("", s)
    s = s.replace("İ", "i").replace("I", "i").replace("ı", "i")
    s = s.lower()
    rep = {
        "č": "ch", "ç": "ch", "š": "sh", "ş": "sh",
        "ž": "zh", "ŋ": "ng", "ñ": "ny", "ä": "e",
        "ö": "o", "ü": "u", "ğ": "g", "ß": "ss",
        "’": "'", "‘": "'", "ʾ": "", "ʿ": "",
    }
    out = []
    for ch in s:
        if ch in rep:
            out.append(rep[ch])
        else:
            decomp = unicodedata.normalize("NFD", ch)
            for dc in decomp:
                if not unicodedata.combining(dc):
                    out.append(dc)
    res = "".join(out)
    res = re.sub(r"\s+", " ", res).strip()
    return res


def expand_editorial_parens(s: str) -> str:
    """
    Expand editorial parentheses in headwords/phrases:
    'iki y(e)g(i)rmi bölök nom' -> 'iki yegirmi bölök nom'
    '(a)b' -> 'ab'
    Only affects short 1-3 letter orthographic parens inside headwords.
    """
    return EDITORIAL_PAREN_RE.sub(r"\1", nfc(s))


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def build_database(in_dir: str, deliverables_dir: str, db_path: str):
    if os.path.exists(db_path):
        os.remove(db_path)
    os.makedirs(os.path.dirname(db_path), exist_ok=True)

    conn = sqlite3.connect(db_path)
    conn.execute("PRAGMA page_size = 4096;")
    conn.execute("PRAGMA journal_mode = DELETE;")
    conn.execute("PRAGMA foreign_keys = ON;")

    cur = conn.cursor()

    cur.executescript("""
    CREATE TABLE source_metadata (
        key TEXT PRIMARY KEY,
        value TEXT NOT NULL
    );

    CREATE TABLE page_map (
        printed_page INTEGER PRIMARY KEY,
        pdf_page INTEGER NOT NULL UNIQUE,
        verified INTEGER NOT NULL,
        visible_number INTEGER
    );

    CREATE TABLE roman_page_map (
        roman_page TEXT PRIMARY KEY,
        pdf_page INTEGER NOT NULL,
        verified INTEGER NOT NULL
    );

    CREATE TABLE abbreviations (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        abbr TEXT NOT NULL,
        expansion TEXT NOT NULL,
        roman_page TEXT NOT NULL,
        pdf_page INTEGER NOT NULL
    );
    CREATE INDEX idx_abbr_key ON abbreviations(abbr);

    CREATE TABLE symbols (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        symbol TEXT NOT NULL,
        explanation TEXT NOT NULL,
        roman_page TEXT NOT NULL,
        pdf_page INTEGER NOT NULL
    );

    CREATE TABLE entries (
        entry_id TEXT PRIMARY KEY,
        parent_id TEXT REFERENCES entries(entry_id),
        entry_type TEXT NOT NULL,
        display_form TEXT NOT NULL,
        base_form TEXT NOT NULL,
        homograph_number INTEGER,
        section TEXT NOT NULL,
        source_order INTEGER NOT NULL UNIQUE,
        printed_page_start INTEGER NOT NULL,
        printed_page_end INTEGER NOT NULL,
        pdf_page_start INTEGER NOT NULL,
        pdf_page_end INTEGER NOT NULL,
        original_text TEXT NOT NULL,
        usage_labels TEXT NOT NULL,
        etymology TEXT NOT NULL,
        notes TEXT NOT NULL,
        extraction_status TEXT NOT NULL,
        ou_script_form TEXT,
        ou_script_provenance TEXT
    );
    CREATE INDEX idx_entries_parent ON entries(parent_id, source_order);
    CREATE INDEX idx_entries_section ON entries(section, source_order);
    CREATE INDEX idx_entries_page ON entries(printed_page_start, source_order);
    CREATE INDEX idx_entries_type ON entries(entry_type);

    CREATE TABLE senses (
        sense_id INTEGER PRIMARY KEY AUTOINCREMENT,
        entry_id TEXT NOT NULL REFERENCES entries(entry_id),
        sense_order INTEGER NOT NULL,
        german_text TEXT NOT NULL,
        turkish_text TEXT NOT NULL,
        notes TEXT NOT NULL,
        raw_segment TEXT NOT NULL
    );
    CREATE INDEX idx_senses_entry ON senses(entry_id, sense_order);

    CREATE TABLE variants (
        variant_id INTEGER PRIMARY KEY AUTOINCREMENT,
        entry_id TEXT NOT NULL REFERENCES entries(entry_id),
        variant_form TEXT NOT NULL,
        variant_type TEXT NOT NULL
    );
    CREATE INDEX idx_variants_entry ON variants(entry_id);

    CREATE TABLE entry_references (
        ref_id INTEGER PRIMARY KEY AUTOINCREMENT,
        entry_id TEXT NOT NULL REFERENCES entries(entry_id),
        ref_type TEXT NOT NULL,
        target_raw TEXT NOT NULL,
        target_base TEXT NOT NULL,
        target_homograph INTEGER,
        resolved_entry_id TEXT REFERENCES entries(entry_id),
        resolution_status TEXT NOT NULL,
        candidate_ids_json TEXT
    );
    CREATE INDEX idx_refs_entry ON entry_references(entry_id);
    CREATE INDEX idx_refs_resolved ON entry_references(resolved_entry_id);

    CREATE TABLE source_spans (
        span_id INTEGER PRIMARY KEY AUTOINCREMENT,
        entry_id TEXT NOT NULL REFERENCES entries(entry_id),
        printed_page INTEGER NOT NULL,
        pdf_page INTEGER NOT NULL,
        col_index INTEGER NOT NULL,
        bbox_json TEXT NOT NULL,
        text_order INTEGER NOT NULL
    );
    CREATE INDEX idx_spans_entry ON source_spans(entry_id, text_order);

    CREATE TABLE search_keys (
        key_id INTEGER PRIMARY KEY AUTOINCREMENT,
        entry_id TEXT NOT NULL REFERENCES entries(entry_id),
        key_strict TEXT NOT NULL,
        key_relaxed TEXT NOT NULL,
        key_kind TEXT NOT NULL,
        matched_text TEXT NOT NULL,
        priority INTEGER NOT NULL
    );
    CREATE INDEX idx_sk_strict ON search_keys(key_strict, priority);
    CREATE INDEX idx_sk_relaxed ON search_keys(key_relaxed, priority);
    CREATE INDEX idx_sk_entry ON search_keys(entry_id);

    -- FTS4 with unicode61 tokenizer: guaranteed supported on Android SQLite API 24..37+
    CREATE VIRTUAL TABLE reverse_fts USING fts4(
        entry_id,
        sense_id,
        lang_scope,
        text_strict,
        text_folded,
        notindexed=entry_id,
        notindexed=sense_id,
        notindexed=lang_scope,
        tokenize=unicode61 "remove_diacritics=0"
    );

    CREATE TABLE review_queue (
        review_id INTEGER PRIMARY KEY AUTOINCREMENT,
        record_id TEXT,
        printed_page INTEGER,
        pdf_page INTEGER,
        display_form TEXT,
        issue_code TEXT,
        evidence TEXT,
        proposed_action TEXT
    );
    """)

    # 1. Metadata & page maps
    meta = json.load(open(os.path.join(in_dir, "source_metadata.json"), encoding="utf-8"))
    meta["data_version"] = DATA_VERSION
    for k, v in meta.items():
        val = json.dumps(v, ensure_ascii=False) if isinstance(v, (list, dict, bool)) else str(v)
        cur.execute("INSERT INTO source_metadata(key, value) VALUES (?, ?)", (k, val))

    pm = json.load(open(os.path.join(in_dir, "page_map.json"), encoding="utf-8"))
    for r in pm["dictionary_pages"]:
        cur.execute(
            "INSERT INTO page_map(printed_page, pdf_page, verified, visible_number) VALUES (?, ?, ?, ?)",
            (r["printed_page"], r["pdf_page"], 1 if r["verified"] else 0, r["visible_number"]),
        )
    for r in pm["roman_pages"]:
        cur.execute(
            "INSERT INTO roman_page_map(roman_page, pdf_page, verified) VALUES (?, ?, ?)",
            (r["roman_page"], r["pdf_page"], 1 if r["verified"] else 0),
        )

    # 2. Abbreviations & symbols
    abbrevs = json.load(open(os.path.join(in_dir, "abbreviations.json"), encoding="utf-8"))
    for a in abbrevs:
        cur.execute(
            "INSERT INTO abbreviations(abbr, expansion, roman_page, pdf_page) VALUES (?, ?, ?, ?)",
            (a["abbr"], a["expansion"], a["roman_page"], a["pdf_page"]),
        )
    symbols = json.load(open(os.path.join(in_dir, "symbols.json"), encoding="utf-8"))
    for s in symbols:
        cur.execute(
            "INSERT INTO symbols(symbol, explanation, roman_page, pdf_page) VALUES (?, ?, ?, ?)",
            (s["symbol"], s["explanation"], s["roman_page"], s["pdf_page"]),
        )

    # 3. Entries (insert parent entries first so foreign key parent_id is always satisfied!)
    jsonl_path = os.path.join(deliverables_dir, "dictionary_entries.jsonl")
    entries = [json.loads(ln) for ln in open(jsonl_path, encoding="utf-8")]
    # Sort so parent_id is NULL first (main entries), then subentries
    ordered_for_fk = sorted(entries, key=lambda e: (0 if e["parent_id"] is None else 1, e["source_order"]))

    for e in ordered_for_fk:
        cur.execute("""
            INSERT INTO entries (
                entry_id, parent_id, entry_type, display_form, base_form,
                homograph_number, section, source_order,
                printed_page_start, printed_page_end, pdf_page_start, pdf_page_end,
                original_text, usage_labels, etymology, notes, extraction_status,
                ou_script_form, ou_script_provenance
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL)
        """, (
            e["entry_id"], e["parent_id"], e["entry_type"], e["display_form"], e["base_form"],
            e["homograph_number"], e["section"], e["source_order"],
            e["printed_page_start"], e["printed_page_end"], e["pdf_page_start"], e["pdf_page_end"],
            e["original_text"], json.dumps(e["usage_labels"], ensure_ascii=False),
            e["etymology"], e["notes"], e["extraction_status"],
        ))

    # 4. Senses, variants, references, spans, search_keys, reverse_fts
    sk_batch = []
    fts_batch = []

    for e in entries:
        eid = e["entry_id"]
        is_redir = e["entry_type"] in ("redirect_main", "redirect_subentry")
        is_sub = e["entry_type"] in ("subentry", "redirect_subentry")

        # Senses + reverse_fts
        for s in e["senses"]:
            cur.execute("""
                INSERT INTO senses(entry_id, sense_order, german_text, turkish_text, notes, raw_segment)
                VALUES (?, ?, ?, ?, ?, ?)
            """, (eid, s["sense_order"], s["german_text"], s["turkish_text"], s["notes"], s["raw_segment"]))
            sid = cur.lastrowid
            if s["german_text"]:
                fts_batch.append((
                    eid, sid, "de",
                    strict_lower_ou(s["german_text"]),
                    fold_relaxed_single(s["german_text"]),
                ))
            if s["turkish_text"]:
                fts_batch.append((
                    eid, sid, "tr",
                    turkish_lower(s["turkish_text"]),
                    fold_relaxed_single(s["turkish_text"]),
                ))

        # Etymology & notes in reverse_fts (distinct lang_scope so UI separates them from translations!)
        if e["etymology"]:
            fts_batch.append((
                eid, 0, "etym",
                strict_lower_ou(e["etymology"]),
                fold_relaxed_single(e["etymology"]),
            ))
        if e["notes"]:
            fts_batch.append((
                eid, 0, "note",
                strict_lower_ou(e["notes"]),
                fold_relaxed_single(e["notes"]),
            ))

        # Variants
        for v in e["variants"]:
            cur.execute(
                "INSERT INTO variants(entry_id, variant_form, variant_type) VALUES (?, ?, ?)",
                (eid, v["variant_form"], v["variant_type"]),
            )

        # References
        for r in e["references"]:
            cand_json = json.dumps(r["candidate_ids"], ensure_ascii=False) if r.get("candidate_ids") else None
            cur.execute("""
                INSERT INTO entry_references(
                    entry_id, ref_type, target_raw, target_base, target_homograph,
                    resolved_entry_id, resolution_status, candidate_ids_json
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """, (
                eid, r["ref_type"], r["target_raw"], r["target_base"], r["target_homograph"],
                r["resolved_entry_id"], r["resolution_status"], cand_json,
            ))

        # Source spans
        for sp in e["source_spans"]:
            cur.execute("""
                INSERT INTO source_spans(entry_id, printed_page, pdf_page, col_index, bbox_json, text_order)
                VALUES (?, ?, ?, ?, ?, ?)
            """, (eid, sp["printed_page"], sp["pdf_page"], sp["col"], json.dumps(sp["bbox"]), sp["text_order"]))

        # Search keys (deduplicated per entry)
        seen_sk = set()

        def add_key(strict_k: str, relaxed_k: str, kind: str, matched: str, prio: int):
            if not strict_k and not relaxed_k:
                return
            sig = (strict_k, relaxed_k, kind)
            if sig in seen_sk:
                return
            seen_sk.add(sig)
            sk_batch.append((eid, strict_k, relaxed_k, kind, matched, prio))

        df = e["display_form"]
        bf = e["base_form"]
        base_prio = 3 if is_redir else (2 if is_sub else 1)

        # 1. Exact display form (with homograph superscript if present)
        if df:
            add_key(strict_lower_ou(df), fold_relaxed_single(bf), "display_exact", df, base_prio)
            # Also ASCII-prefixed homograph like '1a', '2a', '3a', '4a' in relaxed!
            if e["homograph_number"] is not None:
                ascii_hom = f"{e['homograph_number']}{strict_lower_ou(bf)}"
                add_key(ascii_hom, f"{e['homograph_number']}{fold_relaxed_single(bf)}", "homograph_ascii", df, base_prio)

        # 2. Bare base form (without homograph number, so searching 'a' returns ¹a, ²a, ³a, ⁴a!)
        if bf:
            add_key(strict_lower_ou(bf), fold_relaxed_single(bf), "base_exact", df, base_prio)
            # Leading '*' stripped variant for emended forms like *žin-waŋ-pa-ke -> žin-waŋ-pa-ke
            if bf.startswith("*"):
                no_star = bf[1:].strip()
                add_key(strict_lower_ou(no_star), fold_relaxed_single(no_star), "emended_bare", df, base_prio + 1)

        # 3. Editorial parenthesis expansion: e.g. 'iki y(e)g(i)rmi bölök nom' -> 'iki yegirmi bölök nom'
        if bf and "(" in bf:
            exp = expand_editorial_parens(bf)
            if exp != bf:
                add_key(strict_lower_ou(exp), fold_relaxed_single(exp), "editorial_expanded", df, base_prio + 1)

        # 4. Digraph alias (č/ch, š/sh, ž/zh, ŋ/ng, ñ/ny, ä/e)
        if bf:
            dg = fold_relaxed_digraph(bf)
            fl = fold_relaxed_single(bf)
            if dg != fl:
                add_key("", dg, "digraph_alias", df, base_prio + 4)

        # 5. Attested variants (~)
        for v in e["variants"]:
            vf = v["variant_form"]
            add_key(strict_lower_ou(vf), fold_relaxed_single(vf), "variant", vf, 2)
            if "(" in vf:
                vexp = expand_editorial_parens(vf)
                if vexp != vf:
                    add_key(strict_lower_ou(vexp), fold_relaxed_single(vexp), "variant_editorial", vf, 3)
            vdg = fold_relaxed_digraph(vf)
            if vdg != fold_relaxed_single(vf):
                add_key("", vdg, "variant_digraph", vf, 6)

        # 6. Multiword phrase suffixes & interior tokens (for finding phrases by middle/last element!)
        if bf and " " in bf:
            tokens_raw = bf.split()
            exp_bf = expand_editorial_parens(bf)
            tokens_exp = exp_bf.split()
            # Index every suffix starting at word 1..N-1 (e.g. 'y(e)g(i)rmi bölök nom', 'bölök nom', 'nom')
            for start_i in range(1, len(tokens_raw)):
                suf_raw = " ".join(tokens_raw[start_i:])
                add_key(strict_lower_ou(suf_raw), fold_relaxed_single(suf_raw), "phrase_suffix", df, 4)
                suf_dg = fold_relaxed_digraph(suf_raw)
                if suf_dg != fold_relaxed_single(suf_raw):
                    add_key("", suf_dg, "phrase_suffix_digraph", df, 6)
            if exp_bf != bf:
                for start_i in range(1, len(tokens_exp)):
                    suf_exp = " ".join(tokens_exp[start_i:])
                    add_key(strict_lower_ou(suf_exp), fold_relaxed_single(suf_exp), "phrase_suffix_expanded", df, 4)

    cur.executemany("""
        INSERT INTO search_keys(entry_id, key_strict, key_relaxed, key_kind, matched_text, priority)
        VALUES (?, ?, ?, ?, ?, ?)
    """, sk_batch)

    cur.executemany("""
        INSERT INTO reverse_fts(entry_id, sense_id, lang_scope, text_strict, text_folded)
        VALUES (?, ?, ?, ?, ?)
    """, fts_batch)

    # 5. Review queue
    import csv
    rq_csv = os.path.join(deliverables_dir, "review_queue.csv")
    if os.path.exists(rq_csv):
        with open(rq_csv, encoding="utf-8") as f:
            for row in csv.DictReader(f):
                cur.execute("""
                    INSERT INTO review_queue(record_id, printed_page, pdf_page, display_form, issue_code, evidence, proposed_action)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                """, (
                    row["record_id"], int(row["printed_page"]), int(row["pdf_page"]),
                    row["display_form"], row["issue_code"], row["evidence"], row["proposed_action"],
                ))

    conn.commit()
    cur.execute("ANALYZE;")
    cur.execute("VACUUM;")
    conn.commit()

    # Integrity & FK checks
    fk_err = cur.execute("PRAGMA foreign_key_check;").fetchall()
    integ = cur.execute("PRAGMA integrity_check;").fetchall()
    assert not fk_err, f"Foreign key violations: {fk_err[:5]}"
    assert integ == [("ok",)], f"Integrity check failed: {integ}"

    # Run built-in SQLite acceptance checks A, B, C, D!
    print("\n=== SQLITE ACCEPTANCE CHECKS ===")
    # A: strict search for 'a'
    res_a = cur.execute("""
        SELECT DISTINCT e.display_form, e.printed_page_start, e.pdf_page_start
        FROM search_keys sk JOIN entries e ON e.entry_id = sk.entry_id
        WHERE sk.key_strict = ? AND sk.key_kind IN ('display_exact','base_exact')
        ORDER BY e.source_order
    """, ("a",)).fetchall()
    print("  Check A (strict 'a'):", res_a)
    assert [r[0] for r in res_a[:4]] == ["¹a", "²a", "³a", "⁴a"], f"Check A failed: {res_a}"

    res_a_verb = cur.execute("""
        SELECT DISTINCT e.display_form, r.target_raw, r.resolution_status
        FROM search_keys sk
        JOIN entries e ON e.entry_id = sk.entry_id
        LEFT JOIN entry_references r ON r.entry_id = e.entry_id
        WHERE sk.key_strict = ? AND sk.key_kind = 'base_exact'
    """, ("a-",)).fetchall()
    print("  Check A (strict 'a-'):", res_a_verb)
    assert any(r[0] == "a-" and r[1] == "²ar-" and r[2] == "resolved" for r in res_a_verb)

    # B: reverse search 'harf' (tr) and 'buchstabe' (de)
    res_b_tr = cur.execute("""
        SELECT e.display_form, s.turkish_text, e.printed_page_start
        FROM reverse_fts f
        JOIN entries e ON e.entry_id = f.entry_id
        JOIN senses s ON s.sense_id = f.sense_id
        WHERE f.lang_scope = 'tr' AND reverse_fts MATCH 'text_strict:harf'
        ORDER BY e.source_order LIMIT 5
    """).fetchall()
    print("  Check B (TR 'harf'):", res_b_tr[:3])
    assert any(r[0] == "³a" and r[2] == 1 for r in res_b_tr)

    res_b_de = cur.execute("""
        SELECT e.display_form, s.german_text, e.printed_page_start
        FROM reverse_fts f
        JOIN entries e ON e.entry_id = f.entry_id
        JOIN senses s ON s.sense_id = f.sense_id
        WHERE f.lang_scope = 'de' AND reverse_fts MATCH 'text_strict:buchstabe'
        ORDER BY e.source_order LIMIT 5
    """).fetchall()
    print("  Check B (DE 'Buchstabe'):", res_b_de[:3])
    assert any(r[0] == "³a" and r[2] == 1 for r in res_b_de)

    # C: phrase lookup 'bölök nom' and relaxed 'iki yegirmi bölök nom'
    res_c1 = cur.execute("""
        SELECT DISTINCT e.display_form, p.display_form, e.printed_page_start, e.pdf_page_start
        FROM search_keys sk
        JOIN entries e ON e.entry_id = sk.entry_id
        LEFT JOIN entries p ON p.entry_id = e.parent_id
        WHERE sk.key_strict >= 'bölök nom' AND sk.key_strict < 'bölök non'
        ORDER BY sk.priority, e.source_order
    """).fetchall()
    print("  Check C1 (phrase 'bölök nom'):", res_c1)
    assert any(r[0] == "iki y(e)g(i)rmi bölök nom" and r[1] == "¹iki" and r[2] == 300 and r[3] == 316 for r in res_c1)

    res_c2 = cur.execute("""
        SELECT DISTINCT e.display_form, p.display_form, e.printed_page_start
        FROM search_keys sk
        JOIN entries e ON e.entry_id = sk.entry_id
        LEFT JOIN entries p ON p.entry_id = e.parent_id
        WHERE sk.key_relaxed = 'iki yegirmi bolok nom'
    """).fetchall()
    print("  Check C2 (relaxed 'iki yegirmi bölök nom'):", res_c2)
    assert any(r[0] == "iki y(e)g(i)rmi bölök nom" and r[1] == "¹iki" for r in res_c2)

    # D: end of dictionary 'žüŋim † → žünkim' (both strict and relaxed digraph 'zhungim')
    res_d = cur.execute("""
        SELECT e.display_form, e.original_text, e.printed_page_start, e.pdf_page_start, r.target_raw, r.resolution_status
        FROM search_keys sk
        JOIN entries e ON e.entry_id = sk.entry_id
        JOIN entry_references r ON r.entry_id = e.entry_id
        WHERE sk.key_relaxed = 'zhungim' OR sk.key_strict = 'žüŋim'
        GROUP BY e.entry_id
    """).fetchall()
    print("  Check D ('žüŋim' / 'zhungim'):", res_d)
    assert any(r[0] == "žüŋim" and r[2] == 929 and r[3] == 945 and r[4] == "žünkim" and r[5] == "resolved" for r in res_d)

    counts = {
        "entries": cur.execute("SELECT COUNT(*) FROM entries").fetchone()[0],
        "senses": cur.execute("SELECT COUNT(*) FROM senses").fetchone()[0],
        "variants": cur.execute("SELECT COUNT(*) FROM variants").fetchone()[0],
        "references": cur.execute("SELECT COUNT(*) FROM entry_references").fetchone()[0],
        "source_spans": cur.execute("SELECT COUNT(*) FROM source_spans").fetchone()[0],
        "search_keys": cur.execute("SELECT COUNT(*) FROM search_keys").fetchone()[0],
        "reverse_fts_rows": cur.execute("SELECT COUNT(*) FROM reverse_fts").fetchone()[0],
        "abbreviations": cur.execute("SELECT COUNT(*) FROM abbreviations").fetchone()[0],
        "symbols": cur.execute("SELECT COUNT(*) FROM symbols").fetchone()[0],
        "db_bytes": os.path.getsize(db_path),
        "db_sha256": sha256_file(db_path),
    }
    conn.close()
    print("\nSQLite build & validation PASSED:", json.dumps(counts, indent=2))
    return counts


def main():
    import gzip
    in_dir = sys.argv[1] if len(sys.argv) > 1 else "data/extracted"
    deliv_dir = sys.argv[2] if len(sys.argv) > 2 else "deliverables"
    db_deliv = os.path.join(deliv_dir, "old_uyghur_dict.db")
    # Use .bin extension (not .gz) because Android AAPT2 automatically strips .gz from assets!
    db_asset_gz = os.path.join("app", "src", "main", "assets", "old_uyghur_dict.db.bin")

    counts = build_database(in_dir, deliv_dir, db_deliv)

    os.makedirs(os.path.dirname(db_asset_gz), exist_ok=True)
    with open(db_deliv, "rb") as src, gzip.open(db_asset_gz, "wb", compresslevel=6) as dst:
        shutil.copyfileobj(src, dst, length=1024 * 1024)

    h = hashlib.sha256()
    with gzip.open(db_asset_gz, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    assert h.hexdigest() == counts["db_sha256"], "Compressed asset DB round-trip SHA-256 mismatch!"
    counts["asset_compressed_file"] = "old_uyghur_dict.db.bin"
    counts["asset_compressed_bytes"] = os.path.getsize(db_asset_gz)
    counts["asset_compressed_sha256"] = sha256_file(db_asset_gz)
    print(f"Compressed validated SQLite DB to {db_asset_gz} ({counts['asset_compressed_bytes']:,} bytes; decompressed SHA-256 verified identical).")

    # Also copy page_map.json and source_metadata.json to deliverables/
    shutil.copy2(os.path.join(in_dir, "page_map.json"), os.path.join(deliv_dir, "page_map.json"))
    shutil.copy2(os.path.join(in_dir, "source_metadata.json"), os.path.join(deliv_dir, "source_metadata.json"))
    with open(os.path.join(deliv_dir, "db_manifest.json"), "w", encoding="utf-8") as f:
        json.dump(counts, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    main()
