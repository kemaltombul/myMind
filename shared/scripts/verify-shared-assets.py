#!/usr/bin/env python3
"""Verify shared font assets, license, and cross-platform sync merge fixtures."""

from __future__ import annotations

import json
import re
import struct
import sys
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FONT_PATH = ROOT / "shared" / "fonts" / "Lora-Regular.ttf"
OFL_PATH = ROOT / "shared" / "fonts" / "OFL.txt"
FIXTURES_PATH = ROOT / "shared" / "fixtures" / "sync-merge-fixtures.json"

REQUIRED_TURKISH_CHARS = [
    ("ş", 0x015F),
    ("ı", 0x0131),
    ("ğ", 0x011F),
    ("ç", 0x00E7),
    ("ü", 0x00FC),
    ("ö", 0x00F6),
    ("İ", 0x0130),
    ("Ş", 0x015E),
    ("Ğ", 0x011E),
    ("Ç", 0x00C7),
    ("Ü", 0x00DC),
    ("Ö", 0x00D6),
]

REQUIRED_CASES = [
    "disjoint_adds",
    "lww_newer_wins",
    "offline_delete_tombstone_wins",
    "equal_timestamp_delete_tiebreak",
    "turkish_unicode_preserved",
]

ISO_UTC_RE = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$")


def parse_ttf_cmap(data: bytes) -> set[int]:
    """Parse TrueType/OpenType cmap table and return all mapped Unicode codepoints."""
    if len(data) < 12:
        raise ValueError("Font file too small for sfnt header")

    sfnt_version, num_tables = struct.unpack(">IH", data[:6])
    valid_versions = (0x00010000, 0x74727565, 0x4F54544F)  # 1.0, 'true', 'OTTO'
    if sfnt_version not in valid_versions:
        raise ValueError(f"Invalid sfnt version: 0x{sfnt_version:08X}")

    cmap_offset = None
    cmap_length = None
    for i in range(num_tables):
        entry_offset = 12 + i * 16
        if entry_offset + 16 > len(data):
            raise ValueError("Truncated sfnt table directory")
        tag, _checksum, offset, length = struct.unpack(
            ">4sIII", data[entry_offset : entry_offset + 16]
        )
        if tag == b"cmap":
            cmap_offset = offset
            cmap_length = length
            break

    if cmap_offset is None or cmap_length is None:
        raise ValueError("Missing 'cmap' table in font")
    if cmap_offset + cmap_length > len(data):
        raise ValueError("Truncated 'cmap' table")

    cmap = data[cmap_offset : cmap_offset + cmap_length]
    _version, num_subtables = struct.unpack(">HH", cmap[:4])

    codepoints: set[int] = set()
    for i in range(num_subtables):
        rec_offset = 4 + i * 8
        if rec_offset + 8 > len(cmap):
            continue
        platform_id, encoding_id, subtable_offset = struct.unpack(
            ">HHI", cmap[rec_offset : rec_offset + 8]
        )
        # Focus on Unicode (platform 0) and Windows Unicode (platform 3, enc 1 or 10)
        is_unicode = platform_id == 0 or (platform_id == 3 and encoding_id in (1, 10))
        if not is_unicode or subtable_offset + 4 > len(cmap):
            continue

        fmt = struct.unpack(">H", cmap[subtable_offset : subtable_offset + 2])[0]
        if fmt == 4:
            _parse_cmap_format4(cmap, subtable_offset, codepoints)
        elif fmt == 12:
            _parse_cmap_format12(cmap, subtable_offset, codepoints)

    if not codepoints:
        raise ValueError("No Unicode codepoints found in font cmap table")
    return codepoints


def _parse_cmap_format4(cmap: bytes, offset: int, out: set[int]) -> None:
    if offset + 14 > len(cmap):
        return
    _fmt, length, _lang, seg_count_x2 = struct.unpack(">HHHH", cmap[offset : offset + 8])
    seg_count = seg_count_x2 // 2
    end_codes_off = offset + 14
    start_codes_off = end_codes_off + seg_count_x2 + 2
    id_delta_off = start_codes_off + seg_count_x2
    id_range_offset_off = id_delta_off + seg_count_x2
    if offset + length > len(cmap) or id_range_offset_off + seg_count_x2 > len(cmap):
        return

    for i in range(seg_count):
        end_code = struct.unpack(">H", cmap[end_codes_off + 2 * i : end_codes_off + 2 * i + 2])[0]
        start_code = struct.unpack(
            ">H", cmap[start_codes_off + 2 * i : start_codes_off + 2 * i + 2]
        )[0]
        id_delta = struct.unpack(">h", cmap[id_delta_off + 2 * i : id_delta_off + 2 * i + 2])[0]
        range_off_pos = id_range_offset_off + 2 * i
        id_range_offset = struct.unpack(">H", cmap[range_off_pos : range_off_pos + 2])[0]

        if start_code == 0xFFFF and end_code == 0xFFFF:
            continue

        for cp in range(start_code, end_code + 1):
            if id_range_offset == 0:
                glyph_id = (cp + id_delta) & 0xFFFF
            else:
                glyph_pos = range_off_pos + id_range_offset + 2 * (cp - start_code)
                if glyph_pos + 2 > len(cmap):
                    continue
                glyph_val = struct.unpack(">H", cmap[glyph_pos : glyph_pos + 2])[0]
                glyph_id = (glyph_val + id_delta) & 0xFFFF if glyph_val != 0 else 0
            if glyph_id != 0:
                out.add(cp)


def _parse_cmap_format12(cmap: bytes, offset: int, out: set[int]) -> None:
    if offset + 16 > len(cmap):
        return
    num_groups = struct.unpack(">I", cmap[offset + 12 : offset + 16])[0]
    groups_off = offset + 16
    for i in range(num_groups):
        rec_off = groups_off + i * 12
        if rec_off + 12 > len(cmap):
            break
        start_cp, end_cp, start_glyph = struct.unpack(">III", cmap[rec_off : rec_off + 12])
        for cp in range(start_cp, end_cp + 1):
            glyph_id = start_glyph + (cp - start_cp)
            if glyph_id != 0:
                out.add(cp)


def verify_font() -> None:
    if not FONT_PATH.is_file():
        raise AssertionError(f"Missing font file: {FONT_PATH}")
    size = FONT_PATH.stat().st_size
    if size <= 50 * 1024:
        raise AssertionError(f"Font file too small ({size} bytes; expected > 51200)")

    codepoints = parse_ttf_cmap(FONT_PATH.read_bytes())
    missing = [
        f"{ch} (U+{cp:04X})" for ch, cp in REQUIRED_TURKISH_CHARS if cp not in codepoints
    ]
    if missing:
        raise AssertionError(f"Font missing Turkish codepoints: {', '.join(missing)}")


def verify_license() -> None:
    if not OFL_PATH.is_file():
        raise AssertionError(f"Missing license file: {OFL_PATH}")
    content = OFL_PATH.read_text(encoding="utf-8").strip()
    if not content:
        raise AssertionError(f"License file is empty: {OFL_PATH}")


def validate_iso_utc(value: object, context: str) -> None:
    if not isinstance(value, str) or not ISO_UTC_RE.match(value):
        raise AssertionError(f"{context}: expected strict ISO-8601 UTC (YYYY-MM-DDTHH:MM:SSZ), got {value!r}")
    try:
        datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ")
    except ValueError as exc:
        raise AssertionError(f"{context}: invalid calendar timestamp {value!r}: {exc}") from exc


def validate_sync_document(doc: object, context: str) -> None:
    if not isinstance(doc, dict):
        raise AssertionError(f"{context}: SyncDocument must be an object")
    expected_top = {"schemaVersion", "categories", "entries"}
    if set(doc.keys()) != expected_top:
        raise AssertionError(f"{context}: keys {set(doc.keys())} != {expected_top}")

    sv = doc["schemaVersion"]
    if type(sv) is not int or sv != 1:
        raise AssertionError(f"{context}: schemaVersion must be integer 1, got {sv!r}")

    categories = doc["categories"]
    if not isinstance(categories, list):
        raise AssertionError(f"{context}.categories must be an array")
    cat_keys = {"id", "name", "isDefault", "createdAt", "updatedAt", "deletedAt"}
    for idx, cat in enumerate(categories):
        ctx = f"{context}.categories[{idx}]"
        if not isinstance(cat, dict) or set(cat.keys()) != cat_keys:
            raise AssertionError(f"{ctx}: keys must be {cat_keys}")
        if not isinstance(cat["id"], str) or not cat["id"]:
            raise AssertionError(f"{ctx}.id must be a non-empty string")
        if not isinstance(cat["name"], str) or not cat["name"]:
            raise AssertionError(f"{ctx}.name must be a non-empty string")
        if type(cat["isDefault"]) is not bool:
            raise AssertionError(f"{ctx}.isDefault must be a boolean")
        validate_iso_utc(cat["createdAt"], f"{ctx}.createdAt")
        validate_iso_utc(cat["updatedAt"], f"{ctx}.updatedAt")
        if cat["deletedAt"] is not None:
            validate_iso_utc(cat["deletedAt"], f"{ctx}.deletedAt")

    entries = doc["entries"]
    if not isinstance(entries, list):
        raise AssertionError(f"{context}.entries must be an array")
    entry_keys = {"id", "text", "categoryId", "createdAt", "updatedAt", "deletedAt"}
    for idx, entry in enumerate(entries):
        ctx = f"{context}.entries[{idx}]"
        if not isinstance(entry, dict) or set(entry.keys()) != entry_keys:
            raise AssertionError(f"{ctx}: keys must be {entry_keys}")
        if not isinstance(entry["id"], str) or not entry["id"]:
            raise AssertionError(f"{ctx}.id must be a non-empty string")
        if not isinstance(entry["text"], str):
            raise AssertionError(f"{ctx}.text must be a string")
        if not isinstance(entry["categoryId"], str) or not entry["categoryId"]:
            raise AssertionError(f"{ctx}.categoryId must be a non-empty string")
        validate_iso_utc(entry["createdAt"], f"{ctx}.createdAt")
        validate_iso_utc(entry["updatedAt"], f"{ctx}.updatedAt")
        if entry["deletedAt"] is not None:
            validate_iso_utc(entry["deletedAt"], f"{ctx}.deletedAt")


def verify_fixtures() -> None:
    if not FIXTURES_PATH.is_file():
        raise AssertionError(f"Missing fixtures file: {FIXTURES_PATH}")
    data = json.loads(FIXTURES_PATH.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or not isinstance(data.get("cases"), list):
        raise AssertionError("Fixtures JSON must have top-level 'cases' array")

    cases = data["cases"]
    if len(cases) < 5:
        raise AssertionError(f"Expected at least 5 cases, found {len(cases)}")

    by_name: dict[str, dict] = {}
    for idx, case in enumerate(cases):
        if not isinstance(case, dict):
            raise AssertionError(f"cases[{idx}] must be an object")
        for key in ("name", "local", "remote", "expected"):
            if key not in case:
                raise AssertionError(f"cases[{idx}] missing key '{key}'")
        name = case["name"]
        if not isinstance(name, str) or not name:
            raise AssertionError(f"cases[{idx}].name must be a non-empty string")
        if name in by_name:
            raise AssertionError(f"Duplicate case name: {name}")
        validate_sync_document(case["local"], f"cases[{name}].local")
        validate_sync_document(case["remote"], f"cases[{name}].remote")
        validate_sync_document(case["expected"], f"cases[{name}].expected")
        by_name[name] = case

    missing_cases = [name for name in REQUIRED_CASES if name not in by_name]
    if missing_cases:
        raise AssertionError(f"Missing required fixture cases: {', '.join(missing_cases)}")

    # Verify equal_timestamp_delete_tiebreak semantics: tombstone wins on identical updatedAt
    tie = by_name["equal_timestamp_delete_tiebreak"]
    found_tiebreak = False
    for section in ("entries", "categories"):
        local_map = {item["id"]: item for item in tie["local"][section]}
        remote_map = {item["id"]: item for item in tie["remote"][section]}
        expected_map = {item["id"]: item for item in tie["expected"][section]}
        for rec_id, loc in local_map.items():
            rem = remote_map.get(rec_id)
            exp = expected_map.get(rec_id)
            if rem and exp and loc["updatedAt"] == rem["updatedAt"]:
                if (loc["deletedAt"] is None) != (rem["deletedAt"] is None):
                    if exp["deletedAt"] is None:
                        raise AssertionError(
                            f"equal_timestamp_delete_tiebreak: record '{rec_id}' expected tombstone (deletedAt != null) to win"
                        )
                    found_tiebreak = True
    if not found_tiebreak:
        raise AssertionError(
            "equal_timestamp_delete_tiebreak must include a record with equal updatedAt where one side is deleted and expected is deleted"
        )

    # Verify turkish_unicode_preserved includes exact Turkish sentences
    turkish_case = by_name["turkish_unicode_preserved"]
    expected_texts = {e["text"] for e in turkish_case["expected"]["entries"]}
    for required_text in (
        "Yoluna baş koy",
        "Küçük yolların kahramanı büyük yolların şaklabanı",
    ):
        if required_text not in expected_texts:
            raise AssertionError(
                f"turkish_unicode_preserved expected entries missing {required_text!r}"
            )


def main() -> int:
    try:
        verify_font()
        verify_license()
        verify_fixtures()
    except Exception as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 1

    print("All shared assets and Turkish glyphs verified")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
