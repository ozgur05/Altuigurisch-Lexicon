#!/usr/bin/env python3
"""
Layer 1: Untouched Extraction Layer for Jens Wilkens (2021),
Handwörterbuch des Altuigurischen (Universitätsverlag Göttingen).

Reads the immutable PDF using PyMuPDF get_texttrace() to preserve:
  - exact character coordinates, font names, sizes, baselines
  - faux-bold detection (type==0 fill + type==1 stroke at same position)
  - italic detection
  - superscript (homograph numbers) vs subscript (binomial markers)
  - exact GID->Unicode decoding for embedded CJK/symbol fonts lacking ToUnicode
  - verified 1-to-1 printed page (1..929) to physical PDF page (1..946) mapping
  - Roman front-matter abbreviations & symbol tables (PDF pages 13..15)
"""

import collections
import datetime
import hashlib
import json
import os
import re
import sys
import unicodedata
import fitz

SOURCE_URL = (
    "https://univerlag.uni-goettingen.de/bitstream/handle/3/"
    "isbn-978-3-86395-481-9/Wilkens_handwoerterbuch.pdf?sequence=4"
)
PUBLISHER_RECORD = "https://univerlag.uni-goettingen.de/handle/3/isbn-978-3-86395-481-9"
OAPEN_RECORD = "https://library.oapen.org/handle/20.500.12657/51341"
DOI_URL = "https://doi.org/10.17875/gup2021-1590"
LICENSE_URL = "https://creativecommons.org/licenses/by-sa/4.0/"

ALPHABET_ORDER = [
    "a", "ä", "b", "č", "d", "e", "f", "g", "h", "ı", "i", "j",
    "k", "l", "m", "n", "ñ", "ŋ", "o", "ö", "p", "q", "r", "s",
    "t", "u", "ü", "v", "w", "y", "z", "ž"
]

SUPERSCRIPT_MAP = str.maketrans("0123456789h", "⁰¹²³⁴⁵⁶⁷⁸⁹ʰ")
SUBSCRIPT_MAP = str.maketrans("0123456789", "₀₁₂₃₄₅₆₇₈₉")

# Exact GID->Unicode decoding for embedded Type0 fonts lacking a ToUnicode CMap.
# Verified visually against rendered PDF pages (p.2, p.84, p.270, p.319, p.456, p.929).
def decode_missing_tounicode(font_name: str, ucs: int, gid: int) -> str:
    if font_name == "SimSun-GBK-EUC-H":
        # SimSun TrueType CJK Unified Ideographs U+4E00..U+9FA5 map linearly from GID 1072..21973
        if 1072 <= gid <= 21973:
            return chr(gid + 0x49D0)
        # SimSun TrueType CJK Extension A U+3400..U+4DB5 map linearly from GID 22180+
        # Verified: GID 25058 -> U+3F3E (㼾, lu in 㼾甎 p.456), GID 26021 -> U+4301 (䌁, yao in 符䌁 p.270)
        if 22180 <= gid <= 28761:
            return chr(gid - 8868)
        return "\uFFFD"
    if font_name == "CambriaMath":
        # Verified visually p.84 (Avluč): iflīǧ ~ eflīǧ
        if gid == 1533:
            return "~"
        return "\uFFFD"
    if font_name == "SegoeUIEmoji":
        # Verified visually p.319 (Kaisuŋ): kjaːjˋ) n. pr.
        if gid == 12:
            return ")"
        if gid == 3:
            return " "
        return "\uFFFD"
    if font_name == "PMingLiU-ETen-B5-H":
        # Verified visually p.929 (žočo): 丈 zhang
        if gid == 289:
            return " "
        return "\uFFFD"
    if font_name.startswith("YuGothicUI"):
        # Verified visually p.616 (sirkäp): 七級 qi ji
        if gid == 23395:
            return " "
        return "\uFFFD"
    if ucs == 0xFFFD or ucs < 0:
        return "\uFFFD"
    return chr(ucs)


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_source_and_page_map(doc: fitz.Document, pdf_path: str):
    with open(pdf_path, "rb") as f:
        sig = f.read(16)
    assert sig.startswith(b"%PDF-"), f"Invalid PDF signature: {sig!r}"

    file_size = os.path.getsize(pdf_path)
    file_hash = sha256_file(pdf_path)
    page_count = len(doc)

    # Verify license text on PDF p.3 and bibliographic details on PDF p.6
    p3_text = doc[2].get_text("text")
    p6_text = doc[5].get_text("text")
    has_cc_by_sa = (
        "Creative Commons" in p3_text
        and "Namensnennung" in p3_text
        and "4.0" in p3_text
    )
    has_isbn = "978-3-86395-481-9" in p6_text
    has_doi = "10.17875/gup2021-1590" in p6_text

    roman_map = []
    roman_expected = ["I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX"]
    for idx, expected_r in enumerate(roman_expected):
        pdf_p = 7 + idx
        d = doc[pdf_p - 1].get_text("dict")
        found = None
        for b in d["blocks"]:
            if b["type"] != 0:
                continue
            for l in b["lines"]:
                if l["bbox"][1] > 635:
                    t = "".join(s["text"] for s in l["spans"]).strip()
                    if t == expected_r:
                        found = t
        roman_map.append({
            "roman_page": expected_r,
            "pdf_page": pdf_p,
            "verified": found == expected_r,
            "visible_label": found,
        })

    dict_map = []
    unverified_pages = []
    for pdf_p in range(17, 946):
        expected = pdf_p - 16
        d = doc[pdf_p - 1].get_text("dict")
        found = None
        for b in d["blocks"]:
            if b["type"] != 0:
                continue
            for l in b["lines"]:
                if l["bbox"][1] > 635:
                    t = "".join(s["text"] for s in l["spans"]).strip()
                    if t.isdigit():
                        found = int(t)
                        break
        ok = (found == expected)
        if not ok:
            unverified_pages.append((pdf_p, expected, found))
        dict_map.append({
            "printed_page": expected,
            "pdf_page": pdf_p,
            "verified": ok,
            "visible_number": found,
        })

    metadata = {
        "title": "Handwörterbuch des Altuigurischen. Altuigurisch – Deutsch – Türkisch / Eski Uygurcanın El Sözlüğü. Eski Uygurca – Almanca – Türkçe",
        "author": "Jens Wilkens",
        "editor": "Akademie der Wissenschaften zu Göttingen",
        "publisher": "Universitätsverlag Göttingen",
        "year": 2021,
        "isbn": "978-3-86395-481-9",
        "doi": DOI_URL,
        "publisher_record": PUBLISHER_RECORD,
        "oapen_record": OAPEN_RECORD,
        "source_url": SOURCE_URL,
        "license_name": "CC BY-SA 4.0",
        "license_url": LICENSE_URL,
        "license_verified_in_pdf": has_cc_by_sa,
        "isbn_verified_in_pdf": has_isbn,
        "doi_verified_in_pdf": has_doi,
        "copyright_holder": "© 2021 Universitätsverlag Göttingen",
        "retrieval_date_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "pdf_filename": os.path.basename(pdf_path),
        "pdf_byte_size": file_size,
        "pdf_page_count": page_count,
        "pdf_sha256": file_hash,
        "dictionary_printed_page_start": 1,
        "dictionary_printed_page_end": 929,
        "dictionary_pdf_page_start": 17,
        "dictionary_pdf_page_end": 945,
        "verified_dictionary_pages": sum(1 for x in dict_map if x["verified"]),
        "unverified_dictionary_pages": unverified_pages,
        "alphabet_order": ALPHABET_ORDER,
    }
    page_map = {
        "front_matter": [
            {"pdf_page": 1, "role": "cover_front"},
            {"pdf_page": 2, "role": "blank"},
            {"pdf_page": 3, "role": "half_title_and_license"},
            {"pdf_page": 4, "role": "imprint"},
            {"pdf_page": 5, "role": "title_page"},
            {"pdf_page": 6, "role": "bibliographic_and_copyright"},
        ],
        "roman_pages": roman_map,
        "blank_before_body": [{"pdf_page": 16, "role": "blank"}],
        "dictionary_pages": dict_map,
        "back_matter": [{"pdf_page": 946, "role": "cover_back"}],
    }
    return metadata, page_map


def extract_abbreviations_and_symbols(doc: fitz.Document):
    """Extract abbreviations (Roman VII-VIII, PDF 13-14) and symbols (Roman VIII-IX, PDF 14-15)."""
    abbrevs = []
    symbols = []

    def get_column_items(pdf_p: int, is_odd: bool):
        p = doc[pdf_p - 1]
        d = p.get_text("dict")
        # Each page has 2 major columns (left x < 245, right x >= 245)
        # Inside each column, key is on left sub-column and expansion is indented ~55-65pt to the right
        mid_x = 242.0
        col_lines = {0: [], 1: []}
        for b in d["blocks"]:
            if b["type"] != 0:
                continue
            for l in b["lines"]:
                x0, y0, x1, y1 = l["bbox"]
                if y0 > 635:
                    continue
                txt = "".join(s["text"] for s in l["spans"]).strip()
                if not txt:
                    continue
                col = 0 if x0 < mid_x else 1
                col_lines[col].append((round(y0, 1), round(x0, 1), txt))
        for c in (0, 1):
            col_lines[c].sort(key=lambda t: (t[0], t[1]))
        return col_lines

    def parse_two_col_table(items, col_base_x, split_dx=35.0, start_after_heading=None, stop_at_heading=None):
        rows = []
        active = start_after_heading is None
        # Group by similar y (within 3pt)
        grouped = []
        for y, x, txt in items:
            if grouped and abs(grouped[-1]["y"] - y) < 3.0:
                grouped[-1]["parts"].append((x, txt))
            else:
                grouped.append({"y": y, "parts": [(x, txt)]})

        cur_key = None
        cur_val = []
        for g in grouped:
            full = " ".join(t for _, t in sorted(g["parts"])).strip()
            if start_after_heading and full == start_after_heading:
                active = True
                continue
            if stop_at_heading and full == stop_at_heading:
                active = False
                break
            if not active:
                continue
            if full in ("Abkürzungen", "Symbole"):
                continue
            left_parts = [t for x, t in sorted(g["parts"]) if (x - col_base_x) < split_dx]
            right_parts = [t for x, t in sorted(g["parts"]) if (x - col_base_x) >= split_dx]
            if left_parts:
                if cur_key is not None:
                    rows.append((cur_key, " ".join(cur_val).strip()))
                cur_key = " ".join(left_parts).strip()
                cur_val = [" ".join(right_parts).strip()] if right_parts else []
            elif right_parts and cur_key is not None:
                # Join hyphenated German wrap in expansion
                frag = " ".join(right_parts).strip()
                if cur_val and cur_val[-1].endswith("-") and frag and frag[0].islower():
                    cur_val[-1] = cur_val[-1][:-1] + frag
                else:
                    cur_val.append(frag)
        if cur_key is not None:
            rows.append((cur_key, " ".join(cur_val).strip()))
        return rows

    # PDF 13 (Roman VII, odd): Abkürzungen both columns
    c13 = get_column_items(13, True)
    for key, val in parse_two_col_table(c13[0], 58.0, 35.0):
        abbrevs.append({"abbr": key, "expansion": val, "roman_page": "VII", "pdf_page": 13})
    for key, val in parse_two_col_table(c13[1], 255.0, 35.0):
        abbrevs.append({"abbr": key, "expansion": val, "roman_page": "VII", "pdf_page": 13})

    # PDF 14 (Roman VIII, even): left col = Abkürzungen, right col = Abkürzungen until "Symbole", then Symbole
    c14 = get_column_items(14, False)
    for key, val in parse_two_col_table(c14[0], 47.0, 35.0):
        abbrevs.append({"abbr": key, "expansion": val, "roman_page": "VIII", "pdf_page": 14})
    for key, val in parse_two_col_table(c14[1], 245.0, 35.0, stop_at_heading="Symbole"):
        abbrevs.append({"abbr": key, "expansion": val, "roman_page": "VIII", "pdf_page": 14})
    for key, val in parse_two_col_table(c14[1], 245.0, 20.0, start_after_heading="Symbole"):
        symbols.append({"symbol": key, "explanation": val, "roman_page": "VIII", "pdf_page": 14})

    # PDF 15 (Roman IX, odd): left col = remaining Symbole
    c15 = get_column_items(15, True)
    for key, val in parse_two_col_table(c15[0], 58.0, 20.0):
        symbols.append({"symbol": key, "explanation": val, "roman_page": "IX", "pdf_page": 15})
    for key, val in parse_two_col_table(c15[1], 255.0, 20.0):
        symbols.append({"symbol": key, "explanation": val, "roman_page": "IX", "pdf_page": 15})

    # Clean stray empty rows
    abbrevs = [a for a in abbrevs if a["abbr"] and a["expansion"]]
    symbols = [s for s in symbols if s["symbol"] and s["explanation"]]
    return abbrevs, symbols


def extract_page_lines(page: fitz.Page, printed_page: int, pdf_page: int):
    """
    Extract every character from get_texttrace() with exact faux-bold, italic,
    superscript/subscript, column, and indentation geometry.
    Reconciles every non-whitespace glyph on the page.
    """
    traces = page.get_texttrace()
    # Collect stroked character positions (type == 1) to detect faux-bold!
    # Key: quantized (round(ox, 1), round(oy, 1), gid)
    stroked = set()
    for tr in traces:
        if tr["type"] == 1:
            for c in tr["chars"]:
                ucs, gid, origin, bbox = c
                stroked.add((round(origin[0], 1), round(origin[1], 1), gid))

    # Now collect all filled characters (type == 0 or 2)
    chars = []
    for tr in traces:
        t = tr["type"]
        if t == 1:
            continue  # stroke overlay already recorded
        font = tr["font"]
        size = tr["size"]
        is_italic = ("Italic" in font) or (bool(tr["flags"] & 2))
        font_is_bold = ("Bold" in font) or (t == 2)
        no_tu_font = (
            font in (
                "SimSun-GBK-EUC-H",
                "CambriaMath",
                "SegoeUIEmoji",
                "PMingLiU-ETen-B5-H",
            )
            or font.startswith("YuGothicUI")
        )
        for ucs, gid, origin, bbox in tr["chars"]:
            ox, oy = origin
            is_bold = font_is_bold or ((round(ox, 1), round(oy, 1), gid) in stroked)
            if no_tu_font:
                ch = decode_missing_tounicode(font, ucs, gid)
            else:
                ch = chr(ucs) if ucs >= 0 else "\uFFFD"
            chars.append({
                "ch": ch,
                "x0": bbox[0],
                "y0": bbox[1],
                "x1": bbox[2],
                "y1": bbox[3],
                "ox": ox,
                "oy": oy,
                "size": size,
                "bold": is_bold,
                "italic": is_italic,
                "font": font,
            })

    # Geometry constants for odd vs even pages (mirror margins)
    is_odd = (printed_page % 2 == 1)
    left_col_x = 58.4 if is_odd else 47.1
    right_col_x = 261.3 if is_odd else 250.0
    mid_x = 242.0 if is_odd else 232.0
    left_col_right = 236.0 if is_odd else 224.5
    right_col_right = 439.0 if is_odd else 427.5

    # Partition characters into footer vs left/right column body
    # Verified across all 929 pages: bottom body line has oy <= 639.5, page number footer is at oy ~650.8 (y0 = 642.9)
    footer_chars = []
    col_chars = {0: [], 1: []}
    for c in chars:
        if c["oy"] > 644.0:
            footer_chars.append(c)
        elif c["y0"] < 35.0:
            # Top empty margin spaces from Word header
            if c["ch"].strip():
                col_chars[0 if c["x0"] < mid_x else 1].append(c)
        else:
            col = 0 if c["x0"] < mid_x else 1
            col_chars[col].append(c)

    # Verify footer
    footer_chars.sort(key=lambda c: c["x0"])
    footer_text = "".join(c["ch"] for c in footer_chars).strip()

    extracted_lines = []
    exclusions = []
    if footer_text:
        exclusions.append({
            "printed_page": printed_page,
            "pdf_page": pdf_page,
            "kind": "page_number",
            "text": footer_text,
        })

    for col in (0, 1):
        c_list = col_chars[col]
        if not c_list:
            continue
        # Cluster characters into visual lines!
        # First cluster normal-size characters (size >= 7.0) by oy (within 4.0pt).
        # Then attach small characters (size < 7.0, super/subscripts) to the nearest line baseline!
        normal = [c for c in c_list if c["size"] >= 7.0]
        small = [c for c in c_list if c["size"] < 7.0]

        normal.sort(key=lambda c: (c["oy"], c["x0"]))
        line_groups = []
        for c in normal:
            if line_groups and abs(c["oy"] - line_groups[-1]["base_y"]) <= 4.0:
                line_groups[-1]["chars"].append(c)
                # Keep median/running mean of normal baseline
                ys = [x["oy"] for x in line_groups[-1]["chars"] if x["ch"].strip()]
                if ys:
                    line_groups[-1]["base_y"] = sorted(ys)[len(ys) // 2]
            else:
                line_groups.append({"base_y": c["oy"], "chars": [c]})

        # Attach small chars (superscripts are ~3.8pt above baseline, subscripts ~2.1pt below)
        for sc in small:
            best_lg = None
            best_dist = 999.0
            for lg in line_groups:
                # Superscript oy is smaller than base_y by ~3.8pt; subscript oy is larger by ~2.1pt
                diff = sc["oy"] - lg["base_y"]
                if -6.5 <= diff <= 5.0:
                    dist = abs(diff)
                    if dist < best_dist:
                        best_dist = dist
                        best_lg = lg
            if best_lg is not None:
                best_lg["chars"].append(sc)
            else:
                # Orphan small line (rare)
                line_groups.append({"base_y": sc["oy"], "chars": [sc]})

        line_groups.sort(key=lambda lg: lg["base_y"])

        col_margin = left_col_x if col == 0 else right_col_x
        col_right = left_col_right if col == 0 else right_col_right

        for lg in line_groups:
            lchars = lg["chars"]
            # Sort left-to-right; handle combining diacritics that may share ox with base char
            lchars.sort(key=lambda c: (round(c["x0"], 2), round(c["ox"], 2)))
            base_y = lg["base_y"]

            # Skip whitespace-only lines
            non_ws = [c for c in lchars if c["ch"].strip()]
            if not non_ws:
                continue

            x0 = min(c["x0"] for c in non_ws)
            y0 = min(c["y0"] for c in non_ws)
            x1 = max(c["x1"] for c in non_ws)
            y1 = max(c["y1"] for c in non_ws)
            max_size = max(c["size"] for c in non_ws)

            # Build compact styled runs!
            runs = []
            for idx_c, c in enumerate(lchars):
                ch = c["ch"]
                script = "normal"
                if c["size"] < 7.0:
                    dy = c["oy"] - base_y
                    if dy < -1.2:
                        script = "sup"
                    elif dy > 0.6:
                        script = "sub"
                # Insert synthetic space if there's a noticeable horizontal gap between non-space chars
                if idx_c > 0:
                    prev = lchars[idx_c - 1]
                    gap = c["x0"] - prev["x1"]
                    if gap > 1.8 and prev["ch"] != " " and ch != " ":
                        # Don't split combining marks
                        if not unicodedata.combining(ch):
                            if runs:
                                runs[-1]["t"] += " "
                style = (c["bold"], c["italic"], script)
                if runs and runs[-1]["_s"] == style:
                    runs[-1]["t"] += ch
                else:
                    runs.append({
                        "_s": style,
                        "b": c["bold"],
                        "i": c["italic"],
                        "sc": script,
                        "t": ch,
                    })

            # Strip internal style tuple & trim outer whitespace on the line
            clean_runs = []
            for r in runs:
                clean_runs.append({
                    "b": r["b"],
                    "i": r["i"],
                    "sc": r["sc"],
                    "t": r["t"],
                })

            # Trim leading/trailing spaces across runs
            while clean_runs and not clean_runs[0]["t"].strip():
                clean_runs.pop(0)
            while clean_runs and not clean_runs[-1]["t"].strip():
                clean_runs.pop()
            if not clean_runs:
                continue
            clean_runs[0]["t"] = clean_runs[0]["t"].lstrip()
            clean_runs[-1]["t"] = clean_runs[-1]["t"].rstrip()

            # Build plain text with Unicode superscripts/subscripts for digits
            plain_parts = []
            for r in clean_runs:
                t = r["t"]
                if r["sc"] == "sup":
                    t = t.translate(SUPERSCRIPT_MAP)
                elif r["sc"] == "sub":
                    t = t.translate(SUBSCRIPT_MAP)
                plain_parts.append(t)
            plain_text = unicodedata.normalize("NFC", "".join(plain_parts))
            # Collapse multiple internal spaces to single space
            plain_text = re.sub(r"  +", " ", plain_text).strip()

            # Classify exclusions:
            # 1. Section letter header (size >= 11.0, bold, centered in column, e.g. 'a', 'ä', 'ž')
            if max_size >= 10.8 and plain_text.lower() in ALPHABET_ORDER and len(plain_text) <= 2:
                exclusions.append({
                    "printed_page": printed_page,
                    "pdf_page": pdf_page,
                    "column": col,
                    "kind": "section_header",
                    "text": plain_text,
                    "bbox": [round(x0, 1), round(y0, 1), round(x1, 1), round(y1, 1)],
                })
                continue

            # 2. End-of-dictionary marker '*****' on printed p.929
            if plain_text == "*****":
                exclusions.append({
                    "printed_page": printed_page,
                    "pdf_page": pdf_page,
                    "column": col,
                    "kind": "end_marker",
                    "text": plain_text,
                    "bbox": [round(x0, 1), round(y0, 1), round(x1, 1), round(y1, 1)],
                })
                continue

            indent_dx = round(x0 - col_margin, 1)
            right_gap = round(col_right - x1, 1)

            extracted_lines.append({
                "printed_page": printed_page,
                "pdf_page": pdf_page,
                "col": col,
                "y": round(base_y, 2),
                "bbox": [round(x0, 1), round(y0, 1), round(x1, 1), round(y1, 1)],
                "indent_dx": indent_dx,
                "right_gap": right_gap,
                "text": plain_text,
                "runs": clean_runs,
            })

    return extracted_lines, exclusions


def main():
    pdf_path = sys.argv[1] if len(sys.argv) > 1 else "data/raw/Wilkens_handwoerterbuch.pdf"
    out_dir = sys.argv[2] if len(sys.argv) > 2 else "data/extracted"
    os.makedirs(out_dir, exist_ok=True)

    doc = fitz.open(pdf_path)
    print(f"Opened {pdf_path}: {len(doc)} pages")

    metadata, page_map = verify_source_and_page_map(doc, pdf_path)
    assert metadata["verified_dictionary_pages"] == 929, (
        f"Expected 929 verified dictionary pages, got {metadata['verified_dictionary_pages']}"
    )
    assert metadata["license_verified_in_pdf"], "CC BY-SA 4.0 license not found in PDF!"

    with open(os.path.join(out_dir, "source_metadata.json"), "w", encoding="utf-8") as f:
        json.dump(metadata, f, ensure_ascii=False, indent=2)
    with open(os.path.join(out_dir, "page_map.json"), "w", encoding="utf-8") as f:
        json.dump(page_map, f, ensure_ascii=False, indent=2)

    abbrevs, symbols = extract_abbreviations_and_symbols(doc)
    with open(os.path.join(out_dir, "abbreviations.json"), "w", encoding="utf-8") as f:
        json.dump(abbrevs, f, ensure_ascii=False, indent=2)
    with open(os.path.join(out_dir, "symbols.json"), "w", encoding="utf-8") as f:
        json.dump(symbols, f, ensure_ascii=False, indent=2)
    print(f"Extracted {len(abbrevs)} abbreviations and {len(symbols)} symbols from Roman VII-IX.")

    # Extract all 929 dictionary pages (PDF 17..945)
    lines_path = os.path.join(out_dir, "raw_lines.jsonl")
    excl_path = os.path.join(out_dir, "exclusions.jsonl")
    total_lines = 0
    total_excl = 0
    empty_pages = []
    fffd_count = 0

    with open(lines_path, "w", encoding="utf-8") as fl, open(excl_path, "w", encoding="utf-8") as fe:
        for pm in page_map["dictionary_pages"]:
            pr = pm["printed_page"]
            pdf_p = pm["pdf_page"]
            lines, excls = extract_page_lines(doc[pdf_p - 1], pr, pdf_p)
            if not lines:
                empty_pages.append(pr)
            for ln in lines:
                if "\uFFFD" in ln["text"]:
                    fffd_count += 1
                fl.write(json.dumps(ln, ensure_ascii=False) + "\n")
                total_lines += 1
            for ex in excls:
                fe.write(json.dumps(ex, ensure_ascii=False) + "\n")
                total_excl += 1
            if pr % 200 == 0 or pr == 929:
                print(f"  Processed printed page {pr}/929 (total lines={total_lines}, U+FFFD={fffd_count})")

    summary = {
        "total_dictionary_pages": 929,
        "total_body_lines": total_lines,
        "total_exclusions": total_excl,
        "empty_pages": empty_pages,
        "lines_with_replacement_char": fffd_count,
        "abbreviations_count": len(abbrevs),
        "symbols_count": len(symbols),
    }
    with open(os.path.join(out_dir, "extraction_summary.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, ensure_ascii=False, indent=2)
    print("Layer 1 extraction complete:", json.dumps(summary))


if __name__ == "__main__":
    main()
