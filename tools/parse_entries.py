#!/usr/bin/env python3
"""
Layer 2: Structured Lexicographic Parser for Jens Wilkens (2021),
Handwörterbuch des Altuigurischen.

Reconstructs logical main entries and indented subentries across line,
column, and page breaks; preserves scholarly orthography, homograph numbers,
parent-child relationships, German-Turkish sense pairs, etymology, usage
labels, attested variants, cross-references (with resolution & cycle checks),
multiple source spans, and a structured review queue.
"""

import collections
import csv
import hashlib
import json
import os
import re
import sys
import unicodedata

SUP_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹"
SUP_TO_ASCII = str.maketrans(SUP_DIGITS, "0123456789")
SUB_DIGITS = "₀₁₂₃₄₅₆₇₈₉"

ALPHABET_ORDER = [
    "a", "ä", "b", "č", "d", "e", "f", "g", "h", "ı", "i", "j",
    "k", "l", "m", "n", "ñ", "ŋ", "o", "ö", "p", "q", "r", "s",
    "t", "u", "ü", "v", "w", "y", "z", "ž"
]

USAGE_MARKER_RE = re.compile(r"\((m|c|br|r|tib|p)\)")
SUP_PREFIX_RE = re.compile(r"^([⁰¹²³⁴⁵⁶⁷⁸⁹]+)(.+)$")
REF_TARGET_RE = re.compile(r"→\s*([⁰¹²³⁴⁵⁶⁷⁸⁹]*[^\s,.;:)|→]+(?:\s+[^\s,.;:)|→]+)*)")


def load_section_headers(excl_path: str):
    """Return sorted list of (printed_page, col, y0, letter) for section boundaries."""
    headers = []
    with open(excl_path, "r", encoding="utf-8") as f:
        for ln in f:
            o = json.loads(ln)
            if o.get("kind") == "section_header":
                headers.append((
                    o["printed_page"],
                    o["column"],
                    o["bbox"][1],
                    o["text"].lower(),
                ))
    headers.sort()
    return headers


def load_patches(patches_path: str):
    if not os.path.exists(patches_path):
        return []
    with open(patches_path, "r", encoding="utf-8") as f:
        return json.load(f).get("patches", [])


def render_runs_text(runs) -> str:
    sup_map = str.maketrans("0123456789h", "⁰¹²³⁴⁵⁶⁷⁸⁹ʰ")
    sub_map = str.maketrans("0123456789", "₀₁₂₃₄₅₆₇₈₉")
    parts = []
    for r in runs:
        t = r["t"]
        if r["sc"] == "sup":
            t = t.translate(sup_map)
        elif r["sc"] == "sub":
            t = t.translate(sub_map)
        parts.append(t)
    return unicodedata.normalize("NFC", "".join(parts))


def paren_balance(text: str) -> int:
    return text.count("(") - text.count(")")


def first_non_ws_run(runs):
    for r in runs:
        if r["t"].strip():
            return r
    return runs[0] if runs else {"b": False, "i": False, "sc": "normal", "t": ""}


def has_regular_body_run(runs) -> bool:
    """True if runs contain non-whitespace text that is neither bold nor italic (e.g. German/Turkish meaning or →/||/<)."""
    for r in runs:
        t = r["t"].strip()
        if not t:
            continue
        if not r["b"] and not r["i"]:
            # Ignore a lone ~ connecting two bold/italic variants
            if t != "~":
                return True
    return False


def has_non_bold_body_run(runs) -> bool:
    for r in runs:
        t = r["t"].strip()
        if not t:
            continue
        if not r["b"] and t != "~":
            return True
    return False


def join_lines_runs(lines):
    """
    Reconstruct logical text and styled runs across wrapped lines, carefully
    distinguishing discretionary line-wrap hyphens from real lexical hyphens
    (such as verb-final hyphens like 'a-', 'kıl-', or German compound hyphens
    like 'Dharma-Schatzhaus').
    """
    merged_runs = []
    for idx, ln in enumerate(lines):
        lruns = [dict(r) for r in ln["runs"]]
        if not lruns:
            continue
        if not merged_runs:
            merged_runs.extend(lruns)
            continue

        prev_run = merged_runs[-1]
        next_run = lruns[0]
        prev_txt = prev_run["t"].rstrip()
        next_txt = next_run["t"].lstrip()

        # Check discretionary hyphenation at line break
        if prev_txt.endswith("-") and next_txt:
            first_next_ch = next_txt[0]
            # Is the hyphen part of a bold/italic headword verb stem followed by regular definition?
            is_headword_to_def = (
                (prev_run["b"] and not next_run["b"])
                or (prev_run["i"] and not next_run["i"] and not prev_txt.endswith(" -"))
            )
            # Is it a Turkish/German/Sanskrit word wrapped mid-word (next char is lowercase letter)?
            is_same_style_wrap = (
                not is_headword_to_def
                and not prev_txt.endswith(" -")
                and not prev_txt.endswith("--")
                and len(prev_txt) >= 2
                and prev_txt[-2].isalpha()
                and first_next_ch.isalpha()
                and first_next_ch.islower()
            )
            # Keep hyphen (no space) for German hyphenated compounds like Dharma- + Schatzhaus
            is_compound_hyphen = (
                not is_headword_to_def
                and not prev_txt.endswith(" -")
                and len(prev_txt) >= 2
                and prev_txt[-2].isalpha()
                and first_next_ch.isalpha()
                and first_next_ch.isupper()
            )
            if is_same_style_wrap:
                prev_run["t"] = prev_txt[:-1]
                next_run["t"] = next_txt
                merged_runs.extend(lruns)
                continue
            elif is_compound_hyphen:
                prev_run["t"] = prev_txt
                next_run["t"] = next_txt
                merged_runs.extend(lruns)
                continue

        # Standard line join with single space
        prev_run["t"] = prev_txt + " "
        next_run["t"] = next_txt
        merged_runs.extend(lruns)

    # Coalesce adjacent runs of identical style
    coalesced = []
    for r in merged_runs:
        if coalesced and (
            coalesced[-1]["b"] == r["b"]
            and coalesced[-1]["i"] == r["i"]
            and coalesced[-1]["sc"] == r["sc"]
        ):
            coalesced[-1]["t"] += r["t"]
        else:
            coalesced.append(r)

    full_text = render_runs_text(coalesced)
    full_text = re.sub(r"  +", " ", full_text).strip()
    return full_text, coalesced


def reconstruct_raw_entries(lines_path: str, excl_path: str):
    """Group raw lines into logical raw entries with parent-child links."""
    sec_headers = load_section_headers(excl_path)
    sec_idx = 0
    current_section = "a"

    raw_entries = []
    current_main = None
    current_entry = None
    anomalies = []

    with open(lines_path, "r", encoding="utf-8") as f:
        for line_no, raw_ln in enumerate(f, 1):
            ln = json.loads(raw_ln)
            pr = ln["printed_page"]
            col = ln["col"]
            y = ln["y"]

            # Advance alphabet section if we passed a section header
            while sec_idx < len(sec_headers):
                hp, hc, hy, hlet = sec_headers[sec_idx]
                if (pr, col, y) >= (hp, hc, hy):
                    current_section = hlet
                    sec_idx += 1
                else:
                    break

            r0 = first_non_ws_run(ln["runs"])
            starts_bold = r0["b"]
            starts_italic = r0["i"]
            is_indented = ln["indent_dx"] >= 6.0

            def start_new(is_sub: bool):
                nonlocal current_main, current_entry
                ent = {
                    "is_sub": is_sub,
                    "section": current_section,
                    "parent_idx": current_main["_idx"] if (is_sub and current_main is not None) else None,
                    "lines": [ln],
                    "_idx": len(raw_entries),
                }
                raw_entries.append(ent)
                current_entry = ent
                if not is_sub:
                    current_main = ent
                elif current_main is None:
                    anomalies.append(("orphan_subentry_no_main", pr, col, ln["text"]))

            if not is_indented:
                if starts_bold:
                    # Check if this is a wrapped 2nd bold line of an unfinished main headword
                    if (
                        current_entry is not None
                        and not current_entry["is_sub"]
                        and not has_non_bold_body_run(
                            [r for l in current_entry["lines"] for r in l["runs"]]
                        )
                        and (
                            current_entry["lines"][-1]["right_gap"] < 24.0
                            or current_entry["lines"][-1]["text"].rstrip().endswith(("~", "-", ","))
                        )
                    ):
                        current_entry["lines"].append(ln)
                    else:
                        start_new(is_sub=False)
                else:
                    # Flush-left non-bold line: continuation of current_entry
                    if current_entry is None:
                        anomalies.append(("leading_non_bold_line", pr, col, ln["text"]))
                        start_new(is_sub=False)
                    else:
                        if current_entry["is_sub"]:
                            # Rare: flush-left continuation after subentry (e.g. layout drift)
                            anomalies.append(("flush_left_after_subentry", pr, col, ln["text"]))
                        current_entry["lines"].append(ln)
            else:
                # Indented line (indent_dx >= 6.0)
                if starts_bold:
                    # Rare indented bold line: treat as new main entry if right-shifted column, else flag
                    anomalies.append(("indented_bold_line", pr, col, ln["text"]))
                    start_new(is_sub=False)
                elif current_entry is None or not current_entry["is_sub"]:
                    # Transition from main entry to first subentry!
                    start_new(is_sub=True)
                else:
                    # Already inside a subentry: decide continuation vs new subentry
                    prev_lines = current_entry["lines"]
                    prev_runs = [r for l in prev_lines for r in l["runs"]]
                    prev_text = " ".join(l["text"] for l in prev_lines)
                    last_line_text = prev_lines[-1]["text"].rstrip()
                    last_rg = prev_lines[-1]["right_gap"]

                    is_cont = False
                    if not starts_italic:
                        # Starts with regular text -> continuation of definition/notes
                        is_cont = True
                    elif paren_balance(prev_text) > 0:
                        # Inside unclosed parenthesis (e.g. italic Sanskrit/Chinese/Sogdian etymon)
                        is_cont = True
                    elif not has_regular_body_run(prev_runs):
                        # Previous lines were ALL italic (multi-line phrase headword wrap!)
                        if last_rg < 28.0 or last_line_text.endswith(("~", "-")):
                            is_cont = True
                        else:
                            # Short all-italic line with no definition: unusual, flag & keep separate
                            is_cont = False
                    elif re.search(
                        r"(→|~|<|<<|/|,|;|\(|\|\||s\./bk\.|vgl\./krş\.|Skt\.|Chin\.|Toch[AB]?|Sogd\.|Mo\.|Gr\.|Tib\.|Parth\.|MP|NP|Arab\.|Neupers\.|Khotansak\.|etym\.)$",
                        last_line_text,
                    ):
                        is_cont = True
                    elif last_line_text.endswith("-") and last_rg < 18.0:
                        # Hyphenated italic word wrapped across line inside definition
                        is_cont = True

                    if is_cont:
                        current_entry["lines"].append(ln)
                    else:
                        start_new(is_sub=True)

    return raw_entries, anomalies


def split_headword_and_body(runs, is_sub: bool):
    """
    Use styled runs to split headword cluster (bold for main, leading italic for subentry)
    from the entry body. Bridges single spaces / '~' between headword variants.
    """
    hw_runs = []
    body_start = 0
    n = len(runs)

    def is_hw_run(idx):
        r = runs[idx]
        return r["i"] if is_sub else r["b"]

    idx = 0
    # Allow leading non-italic '*', '[', '(', '<', '{' or leading grammatical note '(auch mit Dat.)' before italic subentry headword
    if is_sub and n >= 2 and not is_hw_run(0):
        t0 = runs[0]["t"].strip()
        if t0 in ("*", "[", "(", "<", "{", "¹", "²", "³", "⁴", "⁵", "1", "2", "3", "4", "5") and is_hw_run(1):
            hw_runs.append(runs[0])
            idx = 1
        elif t0.startswith("(") and t0.endswith(")") and is_hw_run(1):
            # e.g. '(auch mit Dat.) yala kod-' — keep note in body, extract italic headword cleanly
            idx = 1
            while idx < n and is_hw_run(idx):
                hw_runs.append(runs[idx])
                idx += 1
            hw_text = re.sub(r"  +", " ", render_runs_text(hw_runs)).strip()
            body_runs = [runs[0]] + runs[idx:]
            body_text = re.sub(r"  +", " ", render_runs_text(body_runs)).strip()
            return hw_text, body_text, body_runs

    while idx < n:
        r = runs[idx]
        t = r["t"]
        if is_hw_run(idx):
            hw_runs.append(r)
            idx += 1
        elif t.strip() in ("", "~"):
            # Bridge whitespace or '~' only if another headword run follows
            j = idx + 1
            while j < n and runs[j]["t"].strip() == "":
                j += 1
            if j < n and is_hw_run(j):
                hw_runs.append(r)
                idx += 1
            else:
                body_start = idx
                break
        elif hw_runs and t.startswith("-") and not hw_runs[-1]["t"].endswith(" "):
            # Attach non-bold/non-italic verb-final hyphen directly touching headword (e.g. 'aŋtarıl' + '- → ...')
            hw_runs.append({"b": r["b"], "i": r["i"], "sc": r["sc"], "t": "-"})
            rem_t = t[1:]
            if rem_t:
                runs = list(runs)
                runs[idx] = {"b": r["b"], "i": r["i"], "sc": r["sc"], "t": rem_t}
                body_start = idx
            else:
                body_start = idx + 1
            break
        else:
            body_start = idx
            break
    else:
        body_start = n

    hw_text = re.sub(r"  +", " ", render_runs_text(hw_runs)).strip()
    body_runs = runs[body_start:]
    body_text = re.sub(r"  +", " ", render_runs_text(body_runs)).strip()
    return hw_text, body_text, body_runs


def parse_headword_cluster(hw_text: str):
    """
    Split headword cluster on ' ~ ' into primary display_form, homograph_number,
    base_form, and attested alternate variants.
    """
    if not hw_text:
        return "", "", None, []
    # Split on '~' surrounded by spaces (or standalone ~)
    parts = [p.strip() for p in re.split(r"\s*~\s*", hw_text) if p.strip()]
    primary = parts[0] if parts else hw_text
    variants = parts[1:] if len(parts) > 1 else []

    homograph_num = None
    base_form = primary
    m = SUP_PREFIX_RE.match(primary)
    if m:
        homograph_num = int(m.group(1).translate(SUP_TO_ASCII))
        base_form = m.group(2).strip()
    return primary, base_form, homograph_num, variants


def extract_trailing_notes(text: str):
    """
    Extract trailing parenthetical comparative/cross-reference notes such as
    '(s./bk. Mo. a)', '(vgl./krş. TochB ...)', '(→ -y-a)' from the end of a definition.
    """
    notes = []
    cur = text.rstrip()
    while cur.endswith(")"):
        # Find matching '('
        depth = 0
        start = -1
        for i in range(len(cur) - 1, -1, -1):
            if cur[i] == ")":
                depth += 1
            elif cur[i] == "(":
                depth -= 1
                if depth == 0:
                    start = i
                    break
        if start <= 0:
            break
        paren_chunk = cur[start:]
        inner = paren_chunk[1:-1].strip()
        if re.match(r"^(s\./bk\.|vgl\./krş\.|→|s\.|bk\.|vgl\.|krş\.)", inner):
            notes.insert(0, paren_chunk)
            cur = cur[:start].rstrip()
        else:
            break
    return cur, notes


def extract_etymology_prefix(body_text: str, body_runs):
    """
    Separate leading usage labels and etymology prefix ('< ...', '<< ...',
    '(Basiswort ...)', '(erste Silbe ...)') from the definition core.
    Uses styled runs so italic etymon words (e.g. '< Skt. āḥ', '< Chin. 絨錦 rong jin (...)')
    are separated cleanly from the regular German definition!
    """
    text = body_text.strip()
    labels = []
    etym_parts = []

    # Step 1: leading markers like †, (?), (br), (r), (m), (c), (tib), (p) before < or definition
    # Walk prefix tokens while we see markers or etymology markers
    pos = 0
    # Consume leading dagger / (?) / usage parens ONLY before etymology or definition
    while True:
        rem = text[pos:].lstrip()
        adv = len(text[pos:]) - len(rem)
        pos += adv
        m_lbl = re.match(r"^(†|\(\?\)|\((?:m|c|br|r|tib|p)\))\s*", rem)
        if m_lbl:
            labels.append(m_lbl.group(1))
            pos += m_lbl.end()
            continue
        break

    # Step 2: Check for leading etymology starting with '<<', '<', or '(Basiswort' / '(erste Silbe' / '(zweite Silbe' / '(etym.'
    rem = text[pos:].lstrip()
    if rem.startswith("<") or re.match(r"^\((?:Basiswort|erste Silbe|zweite Silbe|dritte Silbe|letzte Silbe|etym\.)", rem):
        # Use body_runs to locate where etymology ends!
        # Find character offset `pos` in rendered body_runs
        # Build char-level style array aligned to normalized body_text
        # Simpler & super reliable: walk runs after pos!
        # In Wilkens, etymology has:
        #   '<' or '<<', language abbr(s), optional CJK, italic etymon(s) (with optional '/' or '~' or ',' chains),
        #   optional parenthetical like '(Spätmittelchin. ...)' or '(Nom. Sg.)' or '(„grün“)' or '(?)',
        #   optional usage label '(m)', '(c)', '(br)', '(r)', '(tib)', '(p)'.
        #   Then the German definition starts with regular non-italic text!
        # Build flat character list with (ch, is_italic) from body_runs
        flat = []
        sup_map = str.maketrans("0123456789h", "⁰¹²³⁴⁵⁶⁷⁸⁹ʰ")
        sub_map = str.maketrans("0123456789", "₀₁₂₃₄₅₆₇₈₉")
        for r in body_runs:
            rt = r["t"]
            if r["sc"] == "sup":
                rt = rt.translate(sup_map)
            elif r["sc"] == "sub":
                rt = rt.translate(sub_map)
            rt = unicodedata.normalize("NFC", rt)
            for ch in rt:
                flat.append((ch, r["i"]))
        # Collapse double spaces in flat to match body_text
        norm_flat = []
        prev_sp = False
        for ch, it in flat:
            if ch == " ":
                if not prev_sp and norm_flat:
                    norm_flat.append((ch, it))
                prev_sp = True
            else:
                norm_flat.append((ch, it))
                prev_sp = False
        while norm_flat and norm_flat[-1][0] == " ":
            norm_flat.pop()

        flat_str = "".join(c for c, _ in norm_flat)
        if flat_str == text:
            # Find end of etymology starting at pos
            i = pos
            n = len(flat_str)
            # Track paren depth & whether we've consumed at least one etymon
            seen_etymon = False
            while i < n:
                # Skip spaces
                while i < n and flat_str[i] == " ":
                    i += 1
                if i >= n:
                    break
                # Stop at '||' or '→'
                if flat_str[i:i+2] == "||" or flat_str[i] == "→":
                    break
                # Handle parenthetical inside or after etymology
                if flat_str[i] == "(":
                    # Find matching ')'
                    depth = 0
                    j = i
                    while j < n:
                        if flat_str[j] == "(":
                            depth += 1
                        elif flat_str[j] == ")":
                            depth -= 1
                            if depth == 0:
                                j += 1
                                break
                        j += 1
                    pchunk = flat_str[i:j]
                    # Usage label right after etymology (e.g. (m), (c), (br), (r))
                    if re.fullmatch(r"\((m|c|br|r|tib|p)\)", pchunk):
                        labels.append(pchunk)
                        i = j
                        continue
                    # Etymology-related parenthetical: Spätmittelchin, Nom., Sg., Pl., (?), Basiswort, erste Silbe, <, ‚...‘, etc.
                    if (
                        not seen_etymon
                        or "<" in pchunk
                        or re.search(
                            r"(Spätmittelchin|Mittelchin|Chin\.|Skt\.|Sogd\.|Toch|Khotan|Parth|MP|Mo\.|Nom\.|Akk\.|Gen\.|Sg\.|Pl\.|manS|sogdS|syrS|Basiswort|Silbe|\?|‚|‘|„|“|')",
                            pchunk,
                        )
                    ):
                        etym_parts.append(pchunk)
                        i = j
                        seen_etymon = True
                        continue
                    else:
                        # Regular definition parenthetical like '(ein Lehrer)' -> stop etymology!
                        break

                # Consume '<', '<<', '/', '~', ',', ';' connectors inside etymology
                m_conn = re.match(r"^(<<|<|/|~|,|;)\s*", flat_str[i:])
                if m_conn:
                    etym_parts.append(m_conn.group(1))
                    i += m_conn.end()
                    continue

                # Consume language abbreviations (e.g., Skt., TochA, TochB, Chin., Sogd., Mo., MP, Parth., Arab., Neupers., Gr., etc.)
                m_lang = re.match(
                    r"^(?:Skt\.|BHS|TochA/B|TochA|TochB|Toch\.?|Chin\.|Spätmittelchin\.|Mittelchin\.|Sogd\.|MSogd\.|CSogd\.|Parth\.|MP|NP|Neupers\.|Arab\.|Gr\.|Lat\.|Mo\.|MMo\.|Tib\.|Tang\.|Khotansak\.|Altkhotansak\.|Spätkhotansak\.|Tumšuksak\.|Mittelind\.|Mitteliran\.|Baktr\.|Syr\.|Hebr\.|Atü\.|Altuig\.|Uig\.|Čag\.|Alt\.|Jak\.|Tuw\.|Türk\.|Ttü\.|PrototochA|Pāli|Prākrit|Gāndhārī|iran\.|ind\.|chin\.|wohl|oder|vielleicht|und|mit|aus)(?=\s|$|[),;:/])",
                    flat_str[i:],
                )
                if m_lang and (not seen_etymon or (etym_parts and etym_parts[-1] in ("<", "<<", "/", "~", ",", ";"))):
                    etym_parts.append(m_lang.group(0))
                    i += m_lang.end()
                    continue

                # Consume italic tokens OR non-Latin (CJK, Greek, Cyrillic, Syriac, Arabic, Sogdian) tokens!
                # Check if token starting at i is italic or non-Latin
                j = i
                has_it_or_nonlatin = False
                while j < n and flat_str[j] != " ":
                    ch_j, it_j = norm_flat[j]
                    cp = ord(ch_j)
                    if it_j or (cp >= 0x0370 and ch_j not in "—–‘’“”„…†→"):
                        has_it_or_nonlatin = True
                    j += 1
                tok = flat_str[i:j]
                if has_it_or_nonlatin and tok not in ("||", "→"):
                    etym_parts.append(tok)
                    i = j
                    seen_etymon = True
                    continue
                # What about Sogdian/Parthian transliterations printed in regular Gentium right after 'Sogd.' / 'Parth.' / 'MSogd.'?
                # Look at p.929: '< Sogd. zmwxtwγ rwc', '< Sogd. zyrʾkk', '< Sogd. zrywnc', '< Sogd. žwxšqy'!
                # Notice Sogdian transliteration is printed in REGULAR font (no vowels or contains ʾ/γ/š/ž/β/δ)!
                if etym_parts and any(
                    ep in ("Sogd.", "MSogd.", "CSogd.", "Parth.", "MP", "Syr.", "Arab.")
                    for ep in etym_parts[-3:]
                ):
                    # Heuristic: short ASCII/Semitic consonant string (not German capitalized noun like 'Name' or 'Zeit' or 'Schüler' or 'n.')
                    if (
                        tok not in ("n.", "Name", "Zeit", "Schüler", "der", "die", "das", "ein", "eine", "einer")
                        and not tok.endswith(".")
                        and (
                            any(c in tok for c in "ʾʿγβδθšžčŋ")
                            or (tok.islower() and len(tok) <= 14 and not re.search(r"[äöüß]", tok) and sum(c in "aeiou" for c in tok) <= 1)
                        )
                    ):
                        etym_parts.append(tok)
                        i = j
                        seen_etymon = True
                        continue
                break

            # Advance past trailing usage labels like (m) (c) (br) right after etymology
            while i < n:
                while i < n and flat_str[i] == " ":
                    i += 1
                m_lbl = re.match(r"^(†|\(\?\)|\((?:m|c|br|r|tib|p)\))\s*", flat_str[i:])
                if m_lbl:
                    labels.append(m_lbl.group(1))
                    i += m_lbl.end()
                    continue
                break

            etym_str = re.sub(r"\s+", " ", " ".join(etym_parts)).strip()
            # Clean spacing around punctuation in etym_str
            etym_str = etym_str.replace(" ,", ",").replace(" ;", ";")
            def_text = flat_str[i:].strip()
            return labels, etym_str, def_text

    # Fallback if no etymology prefix
    return labels, "", text[pos:].strip()


def split_top_level(text: str, sep: str):
    """Split text by sep only at parenthesis/bracket depth 0."""
    parts = []
    depth = 0
    buf = []
    i = 0
    slen = len(sep)
    while i < len(text):
        ch = text[i]
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth = max(0, depth - 1)
        if depth == 0 and text[i:i+slen] == sep:
            parts.append("".join(buf).strip())
            buf = []
            i += slen
            continue
        buf.append(ch)
        i += 1
    parts.append("".join(buf).strip())
    return parts


def parse_senses(def_text: str):
    """
    Parse German || Turkish sense pairs strictly in printed order.
    Never invents meanings; if boundary between multiple pairs is uncertain,
    flags needs_review and preserves raw_segment.
    """
    if not def_text:
        return [], [], None

    core_text, trailing_notes = extract_trailing_notes(def_text)
    if "||" not in core_text:
        # Check if core_text has '||' inside trailing notes or no '||' at all
        if "||" in def_text:
            core_text = def_text
            trailing_notes = []
        else:
            return [], trailing_notes, "no_parallel_bar_delimiter"

    bars = core_text.split("||")
    if len(bars) == 2:
        de = bars[0].strip()
        tr = bars[1].strip()
        return [{
            "sense_order": 1,
            "german_text": de,
            "turkish_text": tr,
            "notes": " ".join(trailing_notes),
            "raw_segment": core_text,
        }], trailing_notes, None

    # Multiple '||' pairs (N = len(bars) - 1 pairs)
    # bars[0] = de_1
    # bars[k] (1 <= k < N) = tr_k ; de_{k+1}
    # bars[N] = tr_N
    n_pairs = len(bars) - 1
    de_list = [bars[0].strip()]
    tr_list = []
    uncertain = False

    for k in range(1, n_pairs):
        mid = bars[k].strip()
        semi_parts = split_top_level(mid, ";")
        if len(semi_parts) == 2:
            tr_list.append(semi_parts[0].strip())
            de_list.append(semi_parts[1].strip())
        elif len(semi_parts) > 2:
            # Usually Turkish synonyms joined with ';' before the next German sense (last chunk)
            # Check if last chunk looks German or keep last chunk as next German & flag if ambiguous
            tr_list.append("; ".join(semi_parts[:-1]).strip())
            de_list.append(semi_parts[-1].strip())
            uncertain = True
        else:
            # No top-level semicolon between Turkish_k and German_{k+1}
            uncertain = True
            tr_list.append("")
            de_list.append("")

    tr_list.append(bars[-1].strip())

    if uncertain and any(t == "" and d == "" for t, d in zip(tr_list, de_list)):
        # Boundary uncertain: keep structured fields empty for uncertain pairs, preserve complete passage
        return [{
            "sense_order": 1,
            "german_text": "",
            "turkish_text": "",
            "notes": " ".join(trailing_notes),
            "raw_segment": core_text,
        }], trailing_notes, "uncertain_multi_pair_boundary"

    senses = []
    for idx in range(n_pairs):
        senses.append({
            "sense_order": idx + 1,
            "german_text": de_list[idx],
            "turkish_text": tr_list[idx],
            "notes": (" ".join(trailing_notes) if idx == n_pairs - 1 else ""),
            "raw_segment": f"{de_list[idx]} || {tr_list[idx]}",
        })
    issue = "ambiguous_semicolon_in_multi_pair" if uncertain else None
    return senses, trailing_notes, issue


def extract_references(body_text: str, is_redirect_only: bool):
    """
    Extract all '→ target' references (both direct redirects and inline/parenthetical
    cross-references like '(→ -y-a)', '(→ ²šuk)', 'alter Fehler für → *žin-waŋ-pa-ke').
    Preserves original target string and homograph number.
    """
    refs = []
    if "→" not in body_text:
        return refs

    # For pure redirect chains like '† → žum → ¹žim' or '† → abipiraay → abipiray'
    if is_redirect_only:
        # Strip leading markers up to first →
        after_first = body_text.split("→", 1)[1]
        chain = [p.strip() for p in after_first.split("→") if p.strip()]
        for step_idx, raw_t in enumerate(chain):
            # Strip trailing parenthetical notes like '(s./bk. ...)' if attached
            clean_t = re.split(r"\s+\((?:s\.|bk\.|vgl\.|krş\.)", raw_t)[0].strip()
            clean_t = clean_t.rstrip(".,;)")
            # Support alternative targets like '→ aglatı ~ agladı'
            alt_targets = [x.strip() for x in re.split(r"\s*~\s*", clean_t) if x.strip()]
            for sub_t in alt_targets:
                hom = None
                base_t = sub_t
                m = SUP_PREFIX_RE.match(sub_t)
                if m:
                    hom = int(m.group(1).translate(SUP_TO_ASCII))
                    base_t = m.group(2).strip()
                if sub_t:
                    refs.append({
                        "ref_type": "redirect" if step_idx == 0 else "redirect_chain",
                        "target_raw": sub_t,
                        "target_base": base_t,
                        "target_homograph": hom,
                        "resolved_entry_id": None,
                        "resolution_status": "pending",
                    })
        return refs

    # Inline references inside definitions/notes: e.g. '(→ -y-a)', '(→ ²šuk)', 'für → adaklıg'
    # Match everything after '→ ' up to ')', ';', ',', '||', '→', or Turkish/German words like 'için'
    for m in re.finditer(r"→\s*([^);,|\n→]+)", body_text):
        seg = m.group(1).strip()
        # Trim Turkish postpositions inside notes like '(→ adaklıg için eski bir hata)'
        seg = re.sub(r"\s+(?:için|ve|veya|bzw\.|oder|und|im|in|bei|aus|mit|als|von|für)\b.*$", "", seg).strip()
        seg = seg.rstrip(".,;:")
        if not seg:
            continue
        # Handle '→ ¹a, ²a' or '→ a ~ b' — keep first or split on ' / '
        hom = None
        base_t = seg
        ms = SUP_PREFIX_RE.match(seg)
        if ms:
            hom = int(ms.group(1).translate(SUP_TO_ASCII))
            base_t = ms.group(2).strip()
        refs.append({
            "ref_type": "see_also",
            "target_raw": seg,
            "target_base": base_t,
            "target_homograph": hom,
            "resolved_entry_id": None,
            "resolution_status": "pending",
        })
    return refs


def make_stable_id(section: str, display_form: str, entry_type: str, parent_key: str, occ: int) -> str:
    """
    Generate a durable ID independent of row position or normalized spelling.
    """
    is_sub = "S" if "subentry" in entry_type else "M"
    payload = f"wilkens2021|{section}|{is_sub}|{parent_key}|{display_form}|{occ}"
    digest = hashlib.sha1(payload.encode("utf-8")).hexdigest()[:12]
    return f"ou_{is_sub.lower()}_{digest}"


def main():
    in_dir = sys.argv[1] if len(sys.argv) > 1 else "data/extracted"
    out_dir = sys.argv[2] if len(sys.argv) > 2 else "deliverables"
    os.makedirs(out_dir, exist_ok=True)

    lines_path = os.path.join(in_dir, "raw_lines.jsonl")
    excl_path = os.path.join(in_dir, "exclusions.jsonl")
    patches = load_patches("tools/patches.json")

    print("Reconstructing logical entries from Layer 1 raw lines...")
    raw_entries, recon_anomalies = reconstruct_raw_entries(lines_path, excl_path)
    print(f"Reconstructed {len(raw_entries)} raw logical entries (layout anomalies: {len(recon_anomalies)}).")

    # Build structured entries
    entries = []
    review_queue = []
    id_occ = collections.Counter()
    idx_to_id = {}
    idx_to_display = {}

    for src_order, raw in enumerate(raw_entries, 1):
        lines = raw["lines"]
        is_sub = raw["is_sub"]
        section = raw["section"]

        full_text, merged_runs = join_lines_runs(lines)
        hw_text, body_text, body_runs = split_headword_and_body(merged_runs, is_sub)
        display_form, base_form, homograph_num, alt_variants = parse_headword_cluster(hw_text)

        # Determine parent
        parent_idx = raw["parent_idx"]
        parent_id = idx_to_id.get(parent_idx) if parent_idx is not None else None
        parent_key = idx_to_display.get(parent_idx, "") if parent_idx is not None else ""

        # Check redirect-only: has '→', no '||', and text before '→' is only markers/script labels
        pre_arrow = body_text.split("→", 1)[0].strip() if "→" in body_text else ""
        is_redirect_only = (
            "→" in body_text
            and "||" not in body_text
            and re.fullmatch(
                r"(?:†|\(\?\)|\([a-zA-Z,\s./]+\)|s\.|bk\.|auch|\s)*",
                pre_arrow,
            ) is not None
        )

        if is_sub:
            entry_type = "redirect_subentry" if is_redirect_only else "subentry"
        else:
            entry_type = "redirect_main" if is_redirect_only else "main"

        occ_key = (section, "sub" if is_sub else "main", parent_key, display_form)
        id_occ[occ_key] += 1
        entry_id = make_stable_id(section, display_form, entry_type, parent_key, id_occ[occ_key])
        idx_to_id[raw["_idx"]] = entry_id
        idx_to_display[raw["_idx"]] = display_form

        # Parse labels, etymology, senses, references
        labels, etymology, def_text = extract_etymology_prefix(body_text, body_runs)
        if display_form.startswith("*") or base_form.startswith("*"):
            if "*" not in labels:
                labels.append("*")
        # Also detect † anywhere in pre-definition header
        if "†" in pre_arrow and "†" not in labels:
            labels.append("†")

        senses = []
        trailing_notes = []
        sense_issue = None
        if not is_redirect_only:
            senses, trailing_notes, sense_issue = parse_senses(def_text if def_text else body_text)
        refs = extract_references(body_text, is_redirect_only)

        # Source spans (group consecutive lines on same printed_page & col into spans)
        spans = []
        for l_idx, ln in enumerate(lines):
            pr = ln["printed_page"]
            pdf_p = ln["pdf_page"]
            col = ln["col"]
            b = ln["bbox"]
            if spans and spans[-1]["printed_page"] == pr and spans[-1]["col"] == col:
                sb = spans[-1]["bbox"]
                sb[0] = min(sb[0], b[0])
                sb[1] = min(sb[1], b[1])
                sb[2] = max(sb[2], b[2])
                sb[3] = max(sb[3], b[3])
                spans[-1]["line_count"] += 1
            else:
                spans.append({
                    "printed_page": pr,
                    "pdf_page": pdf_p,
                    "col": col,
                    "bbox": list(b),
                    "text_order": len(spans) + 1,
                    "line_count": 1,
                })

        printed_page_start = spans[0]["printed_page"]
        printed_page_end = spans[-1]["printed_page"]
        pdf_page_start = spans[0]["pdf_page"]
        pdf_page_end = spans[-1]["pdf_page"]

        # Quality / review checks
        issues = []
        if not display_form:
            issues.append(("empty_headword", "Headword could not be isolated from styled runs", "Inspect raw line runs and patch headword boundary"))
        if is_sub and parent_id is None:
            issues.append(("missing_parent", "Indented subentry has no preceding main entry", "Assign parent_id manually"))
        if not is_redirect_only and sense_issue:
            issues.append((sense_issue, f"Sense parsing flagged: {sense_issue}", "Review || delimiter and German/Turkish segmentation"))
        if "\uFFFD" in full_text:
            issues.append(("broken_char_fffd", "Contains Unicode replacement character U+FFFD", "Verify glyph against rendered PDF page"))
        if paren_balance(full_text) != 0:
            issues.append(("unbalanced_parens", f"Parenthesis balance={paren_balance(full_text)}", "Check entry boundary or source typography"))
        if len(display_form) > 120:
            issues.append(("implausibly_long_headword", f"Headword length={len(display_form)}", "Check bold/italic run termination"))

        extraction_status = "needs_review" if issues else "ok"
        for ic, ev, act in issues:
            review_queue.append({
                "record_id": entry_id,
                "printed_page": printed_page_start,
                "pdf_page": pdf_page_start,
                "display_form": display_form[:60],
                "issue_code": ic,
                "evidence": ev,
                "proposed_action": act,
                "excerpt": full_text[:180],
            })

        # Build structured variants list
        variant_objs = [
            {"variant_form": v, "variant_type": "alternate_headword"}
            for v in alt_variants
        ]

        entries.append({
            "entry_id": entry_id,
            "parent_id": parent_id,
            "entry_type": entry_type,
            "display_form": display_form,
            "base_form": base_form,
            "homograph_number": homograph_num,
            "section": section,
            "source_order": src_order,
            "printed_page_start": printed_page_start,
            "printed_page_end": printed_page_end,
            "pdf_page_start": pdf_page_start,
            "pdf_page_end": pdf_page_end,
            "original_text": full_text,
            "usage_labels": labels,
            "etymology": etymology,
            "notes": " ".join(trailing_notes),
            "extraction_status": extraction_status,
            "senses": senses,
            "variants": variant_objs,
            "references": refs,
            "source_spans": spans,
        })

    # === Reference Resolution Pass ===
    # Index entries by exact display_form, (base_form, homograph_number), bare base_form, and variant_form
    by_exact_display = collections.defaultdict(list)
    by_base_hom = collections.defaultdict(list)
    by_bare_base = collections.defaultdict(list)
    by_variant = collections.defaultdict(list)
    by_variant_hom = collections.defaultdict(list)

    for e in entries:
        eid = e["entry_id"]
        if e["display_form"]:
            by_exact_display[e["display_form"]].append(eid)
        if e["base_form"]:
            by_base_hom[(e["base_form"], e["homograph_number"])].append(eid)
            by_bare_base[e["base_form"]].append(eid)
        for v in e["variants"]:
            vf = v["variant_form"]
            by_variant[vf].append(eid)
            if e["homograph_number"] is not None:
                by_variant_hom[(vf, e["homograph_number"])].append(eid)

    entry_by_id = {e["entry_id"]: e for e in entries}

    # Resolve each reference!
    ref_stats = collections.Counter()
    for e in entries:
        eid = e["entry_id"]
        for r in e["references"]:
            t_raw = r["target_raw"]
            t_base = r["target_base"]
            t_hom = r["target_homograph"]

            cands = []
            if t_hom is not None:
                cands = by_base_hom.get((t_base, t_hom), [])
                if not cands:
                    cands = by_exact_display.get(t_raw, [])
                if not cands:
                    cands = by_variant_hom.get((t_base, t_hom), [])
                if not cands:
                    # Try matching headword with editorial parens removed (e.g. ¹ad(ı)n -> ¹adın)
                    dep = re.sub(r"[()]", "", t_base)
                    cands = by_base_hom.get((dep, t_hom), []) or by_variant_hom.get((dep, t_hom), [])
            else:
                # Prefer exact display_form (without homograph number), then bare_base, then variant
                cands = by_exact_display.get(t_raw, [])
                if not cands:
                    cands = by_bare_base.get(t_base, [])
                if not cands:
                    cands = by_variant.get(t_raw, []) or by_variant.get(t_base, [])
                # Case-insensitive exact fallback (e.g. capitalization differences) if still empty
                if not cands and t_base:
                    low = t_base.lower()
                    cands = by_exact_display.get(low, []) or by_bare_base.get(low, [])
                if not cands and ("(" in t_base or ")" in t_base):
                    dep = re.sub(r"[()]", "", t_base)
                    cands = by_exact_display.get(dep, []) or by_bare_base.get(dep, []) or by_variant.get(dep, [])

            # Filter out self-reference unless it's the only candidate
            non_self = [c for c in cands if c != eid]
            if len(non_self) == 1:
                r["resolved_entry_id"] = non_self[0]
                r["resolution_status"] = "resolved"
            elif len(non_self) > 1:
                # If this entry is a subentry and one candidate shares the same parent or is a main entry, disambiguate carefully!
                mains = [c for c in non_self if entry_by_id[c]["entry_type"] in ("main", "redirect_main")]
                same_parent = [c for c in non_self if e["parent_id"] and entry_by_id[c]["parent_id"] == e["parent_id"]]
                if len(same_parent) == 1:
                    r["resolved_entry_id"] = same_parent[0]
                    r["resolution_status"] = "resolved"
                elif len(mains) == 1 and t_hom is None and " " not in t_base:
                    r["resolved_entry_id"] = mains[0]
                    r["resolution_status"] = "resolved"
                else:
                    r["resolved_entry_id"] = None
                    r["resolution_status"] = "ambiguous"
                    r["candidate_ids"] = non_self[:10]
            elif cands == [eid]:
                r["resolved_entry_id"] = None
                r["resolution_status"] = "cyclic"
            else:
                r["resolved_entry_id"] = None
                r["resolution_status"] = "unresolved"

            ref_stats[r["resolution_status"]] += 1

    # Detect 2+ node redirect cycles!
    for e in entries:
        if e["entry_type"] in ("redirect_main", "redirect_subentry") and e["references"]:
            r0 = e["references"][0]
            if r0["resolution_status"] == "resolved":
                seen = {e["entry_id"]}
                cur = r0["resolved_entry_id"]
                hops = 0
                while cur and hops < 12:
                    if cur in seen:
                        r0["resolution_status"] = "cyclic"
                        r0["resolved_entry_id"] = None
                        ref_stats["resolved"] -= 1
                        ref_stats["cyclic"] += 1
                        break
                    seen.add(cur)
                    ce = entry_by_id.get(cur)
                    if ce and ce["entry_type"] in ("redirect_main", "redirect_subentry") and ce["references"]:
                        cur = ce["references"][0].get("resolved_entry_id")
                    else:
                        break
                    hops += 1

    # Add unresolved/cyclic redirects to review_queue
    for e in entries:
        for r in e["references"]:
            if r["ref_type"] == "redirect" and r["resolution_status"] in ("unresolved", "cyclic"):
                review_queue.append({
                    "record_id": e["entry_id"],
                    "printed_page": e["printed_page_start"],
                    "pdf_page": e["pdf_page_start"],
                    "display_form": e["display_form"][:60],
                    "issue_code": f"redirect_{r['resolution_status']}",
                    "evidence": f"Target '{r['target_raw']}' -> {r['resolution_status']}",
                    "proposed_action": "Verify target spelling against PDF or link manually",
                    "excerpt": e["original_text"][:180],
                })

    # Write JSONL export
    jsonl_path = os.path.join(out_dir, "dictionary_entries.jsonl")
    with open(jsonl_path, "w", encoding="utf-8") as f:
        for e in entries:
            f.write(json.dumps(e, ensure_ascii=False) + "\n")

    # Write review_queue.csv (UTF-8 with BOM-free clean UTF-8)
    csv_path = os.path.join(out_dir, "review_queue.csv")
    with open(csv_path, "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(
            f,
            fieldnames=["record_id", "printed_page", "pdf_page", "display_form", "issue_code", "evidence", "proposed_action", "excerpt"],
        )
        w.writeheader()
        for item in review_queue:
            w.writerow(item)

    # Compute exact, non-double-counted summary statistics
    type_counts = collections.Counter(e["entry_type"] for e in entries)
    issue_counts = collections.Counter(item["issue_code"] for item in review_queue)
    total_senses = sum(len(e["senses"]) for e in entries)
    total_variants = sum(len(e["variants"]) for e in entries)
    total_refs = sum(len(e["references"]) for e in entries)
    total_spans = sum(len(e["source_spans"]) for e in entries)
    cross_page_entries = sum(1 for e in entries if e["printed_page_end"] > e["printed_page_start"])
    records_needing_review = len({item["record_id"] for item in review_queue})

    stats = {
        "total_entries": len(entries),
        "entry_types": dict(type_counts),
        "main_entries_total": type_counts["main"] + type_counts["redirect_main"],
        "subentries_total": type_counts["subentry"] + type_counts["redirect_subentry"],
        "redirects_total": type_counts["redirect_main"] + type_counts["redirect_subentry"],
        "total_senses": total_senses,
        "total_variants": total_variants,
        "total_references": total_refs,
        "reference_resolution": dict(ref_stats),
        "total_source_spans": total_spans,
        "cross_page_entries": cross_page_entries,
        "layout_anomalies": len(recon_anomalies),
        "review_queue_items": len(review_queue),
        "distinct_records_needing_review": records_needing_review,
        "review_issue_breakdown": dict(issue_counts),
    }
    with open(os.path.join(out_dir, "parse_stats.json"), "w", encoding="utf-8") as f:
        json.dump(stats, f, ensure_ascii=False, indent=2)

    print("Layer 2 parsing complete!")
    print(json.dumps(stats, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
