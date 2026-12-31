#!/usr/bin/env python3
"""Builds a genuine Pulp 0.6 (schema v1) private-data fixture for the migration evidence run.

The output directory contains:
  pulp.db                                   Room schema v1 database with the 0.6 identity hash
  files/library/legacy.pdf                  managed document
  files/covers/cover_legacy.png             cover image
  files/annotations/<folder>/a_legacy.plp   legacy PLPA v1 ink payload (written by this script,
                                            independent of the Rust encoder)

The fixture is pushed into the debug app's private storage via `run-as` before first launch.
"""
from __future__ import annotations

import hashlib
import json
import math
import shutil
import sqlite3
import struct
import sys
import time
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCHEMA_PATH = ROOT / "core" / "data" / "schemas" / "dev.pumpkinlabs.pulp.core.data.db.PulpDatabase" / "1.json"
SAMPLES = ROOT / "testing" / "samples"
PACKAGE = "dev.pumpkinlabs.pulp.debug"
DOC_ID = "legacy-book-1"
ANN_ID = "legacy-ink-1"
BM_ID = "legacy-bookmark-1"
MAGIC = 0x504C5041
LEGACY_TS = 1_767_225_600_000  # fixed timestamp so the committed PLPA v1 fixture is deterministic


def sha256_hex(data: bytes | str) -> str:
    if isinstance(data, str):
        data = data.encode("utf-8")
    return hashlib.sha256(data).hexdigest()


def text(value: str) -> bytes:
    raw = value.encode("utf-8")
    return struct.pack(">i", len(raw)) + raw


def nullable_text(value: str | None) -> bytes:
    if value is None:
        return struct.pack(">i", -1)
    return text(value)


def encode_plpa_v1(
    annotation_id: str,
    document_id: str,
    page_index: int,
    points: list[tuple[float, float, float, float, int]],
    color_argb: int,
    width_pt: float,
    page_w: float,
    page_h: float,
    created_at: int,
    updated_at: int,
) -> bytes:
    p = bytearray()
    p += text(annotation_id)
    p += text(document_id)
    p += struct.pack(">ii", page_index, 0)  # typeOrdinal 0 = INK
    p += struct.pack(">q", color_argb)
    p += struct.pack(">ff", 1.0, width_pt)
    p += struct.pack(">ii", 0, 0)  # brush BALLPOINT, texture SMOOTH
    p += struct.pack(">f", 0.35)  # smoothing
    p += b"\x01\x01"  # pressureEnabled, taper
    p += struct.pack(">f", 12.0)  # fontSizePt
    p += b"\x00"  # no fill colour
    p += struct.pack(">q", 0)  # seed
    p += struct.pack(">f", 0.0)  # rotationDeg
    p += struct.pack(">i", 0)  # zIndex
    p += nullable_text(None)  # groupId
    p += b"\x00"  # locked
    p += struct.pack(">ff", page_w, page_h)
    p += struct.pack(">qq", created_at, updated_at)
    p += struct.pack(">i", len(points))
    for x, y, pressure, tilt, ts in points:
        p += struct.pack(">ffffq", x, y, pressure, tilt, ts)
    p += struct.pack(">i", 0)  # rects
    p += text("")  # text
    p += struct.pack(">i", -1)  # no image
    p += text("image/png")
    payload = bytes(p)
    crc = zlib.crc32(payload) & 0xFFFFFFFF
    return struct.pack(">III", MAGIC, 1, len(payload)) + payload + struct.pack(">I", crc)


def make_perf_pdf(pages: int = 100) -> bytes:
    """Builds a 100-page PDF with the same generator as the sample books (open-time budget fixture)."""
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    import make_samples as ms

    pdf = ms.Pdf()
    for page_no in range(1, pages + 1):
        p = pdf.new_page()
        ms.add_page_furniture(p, pdf, page_no, pages, "Algorithms Notes")
        p.text(48, 104, f"Chapter {page_no}", size=24, font=2, color=ms.INK)
        p.text(48, 150, ms.LOREM, size=11.5, font=3, color=ms.INK, leading=1.62, max_width=pdf.w - 96)
    return pdf.build(title="Algorithms Notes — 100 pages", author="Sara", subject="Performance fixture")


def build(out_dir: Path, package: str = PACKAGE, with_perf: bool = False) -> dict:
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.mkdir(parents=True)
    schema = json.loads(SCHEMA_PATH.read_text())
    db_spec = schema["database"]

    db_path = out_dir / "pulp.db"
    conn = sqlite3.connect(db_path)
    cur = conn.cursor()
    cur.execute(f"PRAGMA user_version = {db_spec['version']}")
    for entity in db_spec["entities"]:
        table = entity["tableName"]
        cur.execute(entity["createSql"].replace("${TABLE_NAME}", table))
        for index in entity.get("indices", []):
            cur.execute(index["createSql"].replace("${TABLE_NAME}", table))
    for query in db_spec.get("setupQueries", []):
        cur.execute(query)

    now = int(time.time() * 1000)
    pdf_bytes = (SAMPLES / "legacy-book.pdf").read_bytes()
    cover_bytes = (SAMPLES / "legacy-cover.png").read_bytes()
    pdf_sha = sha256_hex(pdf_bytes)
    data_root = f"/data/user/0/{package}/files"
    local_pdf = f"{data_root}/library/legacy.pdf"

    files_dir = out_dir / "files"
    (files_dir / "library").mkdir(parents=True)
    (files_dir / "covers").mkdir(parents=True)
    (files_dir / "library" / "legacy.pdf").write_bytes(pdf_bytes)
    (files_dir / "covers" / "cover_legacy.png").write_bytes(cover_bytes)

    page_w, page_h = 595.0, 842.0
    points = []
    for i in range(28):
        t = i / 27.0
        x = 90.0 + t * 410.0
        y = 330.0 + 70.0 * math.sin(t * math.pi * 2.4) + 40.0 * t
        pressure = 0.55 + 0.35 * math.sin(t * math.pi)
        points.append((round(x, 2), round(y, 2), round(pressure, 3), 0.0, LEGACY_TS + i * 16))
    payload = encode_plpa_v1(ANN_ID, DOC_ID, 1, points, 0xFFE0661B, 4.5, page_w, page_h, LEGACY_TS, LEGACY_TS)
    (SAMPLES / "legacy-annotation.plp").write_bytes(payload)
    folder = sha256_hex(DOC_ID)[:32]
    payload_rel = f"{folder}/a_{sha256_hex(ANN_ID)[:32]}-legacy0-0.plp"
    payload_path = files_dir / "annotations" / payload_rel
    payload_path.parent.mkdir(parents=True, exist_ok=True)
    payload_path.write_bytes(payload)

    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    cur.execute(
        """INSERT INTO documents (id, title, author, subject, uri, mode, localPath, mimeType, sizeBytes, pageCount,
               addedAt, lastOpenedAt, lastModifiedAt, lastPage, lastPageFraction, readingProgress, favorite,
               collectionId, tagsJson, coverFile, sha256, readingStatus, deletedAt, isEncrypted, hasSignatures, hasForms)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        (
            DOC_ID, "کتاب قدیمی من", "امین", "", f"file://{local_pdf}", "MANAGED", local_pdf, "application/pdf",
            len(pdf_bytes), 3, now - 86_400_000, now - 3_600_000, now - 3_600_000, 1, 0.0, 0.4, 1,
            None, "[]", "cover_legacy.png", pdf_sha, "IN_PROGRESS", None, 0, 0, 0,
        ),
    )
    cur.execute(
        """INSERT INTO annotations (id, documentId, pageIndex, type, text, colorArgb, boundsLeft, boundsTop, boundsRight,
               boundsBottom, zIndex, payloadFile, payloadSha256, byteSize, createdAt, updatedAt)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        (
            ANN_ID, DOC_ID, 1, "INK", "", 0xFFE0661B, min(xs), min(ys), max(xs), max(ys), 0,
            payload_rel, sha256_hex(payload), len(payload), LEGACY_TS, LEGACY_TS,
        ),
    )
    cur.execute(
        "INSERT INTO bookmarks (id, documentId, pageIndex, label, kind, createdAt) VALUES (?, ?, ?, ?, ?, ?)",
        (BM_ID, DOC_ID, 1, "نشانک قدیمی", "BOOKMARK", now - 3_000_000),
    )
    if with_perf:
        perf_bytes = make_perf_pdf(100)
        (files_dir / "library" / "perf100.pdf").write_bytes(perf_bytes)
        perf_path = f"{data_root}/library/perf100.pdf"
        cur.execute(
            """INSERT INTO documents (id, title, author, subject, uri, mode, localPath, mimeType, sizeBytes, pageCount,
                   addedAt, lastOpenedAt, lastModifiedAt, lastPage, lastPageFraction, readingProgress, favorite,
                   collectionId, tagsJson, coverFile, sha256, readingStatus, deletedAt, isEncrypted, hasSignatures, hasForms)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            (
                "perf-book-100", "Algorithms Notes — 100 pages", "Sara", "Performance fixture",
                f"file://{perf_path}", "MANAGED", perf_path, "application/pdf", len(perf_bytes), 100,
                now, None, now, 0, 0.0, 0.0, 0, None, "[]", None, sha256_hex(perf_bytes), "UNREAD",
                None, 0, 0, 0,
            ),
        )
    conn.commit()
    cur.execute("PRAGMA integrity_check")
    assert cur.fetchone()[0] == "ok"
    conn.close()

    manifest = {
        "database": "pulp.db",
        "files": sorted(str(p.relative_to(files_dir)) for p in files_dir.rglob("*") if p.is_file()),
        "documentId": DOC_ID,
        "annotationId": ANN_ID,
        "bookmarkId": BM_ID,
    }
    (out_dir / "manifest.json").write_text(json.dumps(manifest, indent=2))
    return manifest


def main() -> int:
    args = sys.argv[1:]
    package = PACKAGE
    with_perf = False
    positional: list[str] = []
    i = 0
    while i < len(args):
        if args[i] == "--package" and i + 1 < len(args):
            package = args[i + 1]
            i += 2
        elif args[i] == "--with-perf":
            with_perf = True
            i += 1
        else:
            positional.append(args[i])
            i += 1
    out = Path(positional[0]) if positional else ROOT / "build" / "legacy-fixture"
    manifest = build(out, package=package, with_perf=with_perf)
    print(json.dumps(manifest, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
