#!/usr/bin/env python3
"""Generates the redistributable sample PDFs used by the emulator evidence run and tests.

Pure Python (no third-party libraries). Output:
  app/src/debug/assets/samples/*.pdf   (debug-only assets imported by the debug seed extra)
  testing/samples/*.pdf                (tests + migration fixture source)
"""
from __future__ import annotations

import os
import sys
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEBUG_SAMPLES = ROOT / "app" / "src" / "debug" / "assets" / "samples"
TESTING_SAMPLES = ROOT / "testing" / "samples"

PAPER = (0.98, 0.953, 0.906)
INK = (0.141, 0.102, 0.063)
MUTED = (0.478, 0.416, 0.345)
PUMPKIN = (0.878, 0.4, 0.106)
AMBER = (0.949, 0.647, 0.255)
BERRY = (0.761, 0.271, 0.416)
TEAL = (0.122, 0.478, 0.427)
VIOLET = (0.424, 0.294, 0.851)
WHITE = (1.0, 1.0, 1.0)
NIGHT = (0.082, 0.071, 0.059)


def esc(text: str) -> str:
    return text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")


def utf16_hex(text: str) -> str:
    return "<FEFF" + text.encode("utf-16-be").hex().upper() + ">"


class Pdf:
    def __init__(self, width: float = 595, height: float = 842):
        self.w = width
        self.h = height
        self.pages: list[list[str]] = []

    def new_page(self) -> "_PageOps":
        ops: list[str] = []
        self.pages.append(ops)
        return _PageOps(self, ops)

    def build(self, title: str = "", author: str = "", subject: str = "") -> bytes:
        objects: list[bytes] = []

        def add(obj: bytes) -> int:
            objects.append(obj)
            return len(objects)

        font_names = ["Helvetica", "Helvetica-Bold", "Times-Roman", "Courier", "Courier-Bold"]
        font_ids = []
        for name in font_names:
            font_ids.append(add(f"<< /Type /Font /Subtype /Type1 /BaseFont /{name} /Encoding /WinAnsiEncoding >>".encode()))

        pages_id_placeholder = len(objects) + 1
        add(b"")  # pages object, filled later
        page_ids = []
        content_ids = []
        for ops in self.pages:
            raw = "\n".join(ops).encode("latin-1")
            comp = zlib.compress(raw, 9)
            cid = add(b"<< /Length " + str(len(comp)).encode() + b" /Filter /FlateDecode >>\nstream\n" + comp + b"\nendstream")
            content_ids.append(cid)
        alphas = [0.22, 0.25, 0.35, 0.4, 0.5, 0.75, 0.85, 0.9]
        gs = " ".join(f"/GA{int(a * 100)} << /Type /ExtGState /ca {a} /CA {a} >>" for a in alphas)
        resources = "<< /Font << " + " ".join(f"/F{i + 1} {fid} 0 R" for i, fid in enumerate(font_ids)) + f" >> /ExtGState << {gs} >> >>"
        for cid in content_ids:
            pid = add(
                f"<< /Type /Page /Parent {pages_id_placeholder} 0 R /MediaBox [0 0 {self.w:g} {self.h:g}] "
                f"/Resources {resources} /Contents {cid} 0 R >>".encode()
            )
            page_ids.append(pid)
        kids = " ".join(f"{pid} 0 R" for pid in page_ids)
        objects[pages_id_placeholder - 1] = f"<< /Type /Pages /Kids [{kids}] /Count {len(page_ids)} >>".encode()
        catalog_id = add(f"<< /Type /Catalog /Pages {pages_id_placeholder} 0 R >>".encode())
        info_parts = []
        if title:
            info_parts.append(f"/Title {utf16_hex(title)}")
        if author:
            info_parts.append(f"/Author {utf16_hex(author)}")
        if subject:
            info_parts.append(f"/Subject {utf16_hex(subject)}")
        info_parts.append("/Creator (Pulp sample generator)")
        info_parts.append("/Producer (Pulp)")
        info_id = add(("<< " + " ".join(info_parts) + " >>").encode())

        out = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
        offsets = [0]
        for idx, obj in enumerate(objects, start=1):
            offsets.append(len(out))
            out += f"{idx} 0 obj\n".encode() + obj + b"\nendobj\n"
        xref_at = len(out)
        out += f"xref\n0 {len(objects) + 1}\n".encode()
        out += b"0000000000 65535 f \n"
        for off in offsets[1:]:
            out += f"{off:010d} 00000 n \n".encode()
        out += (
            f"trailer\n<< /Size {len(objects) + 1} /Root {catalog_id} 0 R /Info {info_id} 0 R >>\n"
            f"startxref\n{xref_at}\n%%EOF\n"
        ).encode()
        return bytes(out)


class _PageOps:
    def __init__(self, pdf: Pdf, ops: list[str]):
        self.pdf = pdf
        self.ops = ops

    def y(self, top: float) -> float:
        return self.pdf.h - top

    def rect(self, x: float, top: float, w: float, h: float, color: tuple[float, float, float], alpha: float = 1.0) -> "_PageOps":
        r, g, b = color
        gs = f"/GA{int(round(alpha * 100))} gs " if alpha < 0.99 else ""
        self.ops.append(f"q {r:.3f} {g:.3f} {b:.3f} rg {gs}{x:.2f} {self.y(top + h):.2f} {w:.2f} {h:.2f} re f Q")
        return self

    def stroke_rect(self, x: float, top: float, w: float, h: float, color: tuple[float, float, float], width: float = 1.2) -> "_PageOps":
        r, g, b = color
        self.ops.append(f"q {r:.3f} {g:.3f} {b:.3f} RG {width:.2f} w {x:.2f} {self.y(top + h):.2f} {w:.2f} {h:.2f} re S Q")
        return self

    def line(self, x1: float, t1: float, x2: float, t2: float, color: tuple[float, float, float], width: float = 1.0) -> "_PageOps":
        r, g, b = color
        self.ops.append(f"q {r:.3f} {g:.3f} {b:.3f} RG {width:.2f} w 1 J {x1:.2f} {self.y(t1):.2f} m {x2:.2f} {self.y(t2):.2f} l S Q")
        return self

    def circle(self, cx: float, top: float, radius: float, color: tuple[float, float, float], alpha: float = 1.0) -> "_PageOps":
        r, g, b = color
        k = 0.5523 * radius
        cy = self.y(top)
        p = (
            f"{cx + radius:.2f} {cy:.2f} m "
            f"{cx + radius:.2f} {cy + k:.2f} {cx + k:.2f} {cy + radius:.2f} {cx:.2f} {cy + radius:.2f} c "
            f"{cx - k:.2f} {cy + radius:.2f} {cx - radius:.2f} {cy + k:.2f} {cx - radius:.2f} {cy:.2f} c "
            f"{cx - radius:.2f} {cy - k:.2f} {cx - k:.2f} {cy - radius:.2f} {cx:.2f} {cy - radius:.2f} c "
            f"{cx + k:.2f} {cy - radius:.2f} {cx + radius:.2f} {cy - k:.2f} {cx + radius:.2f} {cy:.2f} c f"
        )
        gs = f"/GA{int(round(alpha * 100))} gs " if alpha < 0.99 else ""
        self.ops.append(f"q {r:.3f} {g:.3f} {b:.3f} rg {gs}{p} Q")
        return self

    def text(
        self,
        x: float,
        top: float,
        text: str,
        size: float = 12,
        font: int = 1,
        color: tuple[float, float, float] = INK,
        leading: float = 1.45,
        max_width: float | None = None,
    ) -> "_PageOps":
        r, g, b = color
        lines = self.wrap(text, size, font, max_width) if max_width else text.split("\n")
        for i, line in enumerate(lines):
            yy = self.y(top + i * size * leading)
            self.ops.append(f"BT /F{font} {size:.2f} Tf {r:.3f} {g:.3f} {b:.3f} rg 1 0 0 1 {x:.2f} {yy:.2f} Tm ({esc(line)}) Tj ET")
        return self

    @staticmethod
    def wrap(text: str, size: float, font: int, max_width: float) -> list[str]:
        avg = 0.52 if font in (1, 2) else (0.46 if font == 3 else 0.6)
        per_line = max(8, int(max_width / (size * avg)))
        words = text.split()
        lines: list[str] = []
        cur = ""
        for w in words:
            candidate = (cur + " " + w).strip()
            if len(candidate) <= per_line:
                cur = candidate
            else:
                if cur:
                    lines.append(cur)
                cur = w
        if cur:
            lines.append(cur)
        return lines


LOREM = (
    "Reading is a conversation between the page and the mind. A good reader slows down at the right moment, "
    "asks questions, and lets the argument unfold before judging it. The pages that stay with us are rarely the "
    "ones we rushed through; they are the ones we returned to with a pencil in hand. "
    "In this chapter we look at attention as a craft: how to prepare a quiet space, how to mark what matters, "
    "and how to come back to a difficult passage without losing the thread of the whole."
)


def add_page_furniture(p: _PageOps, pdf: Pdf, page_no: int, total: int, label: str) -> None:
    p.rect(0, 0, pdf.w, pdf.h, PAPER)
    p.rect(48, 42, 28, 5, PUMPKIN)
    p.text(84, 46, label.upper(), size=8.5, font=2, color=MUTED)
    p.line(48, 70, pdf.w - 48, 70, (0.906, 0.855, 0.776), 0.8)
    p.line(48, pdf.h - 54, pdf.w - 48, pdf.h - 54, (0.906, 0.855, 0.776), 0.8)
    p.text(48, pdf.h - 42, "PULP LIBRARY", size=8, font=2, color=MUTED)
    p.text(pdf.w - 96, pdf.h - 42, f"{page_no} / {total}", size=8.5, font=2, color=MUTED)


def make_art_of_reading() -> bytes:
    pdf = Pdf()
    total = 6
    # Cover
    p = pdf.new_page()
    p.rect(0, 0, pdf.w, pdf.h, (0.984, 0.953, 0.906))
    p.rect(0, 0, 18, pdf.h, PUMPKIN)
    p.circle(470, 170, 120, AMBER, alpha=0.35)
    p.circle(520, 260, 70, BERRY, alpha=0.25)
    p.rect(64, 150, 62, 8, PUMPKIN)
    p.text(64, 196, "A PRACTICAL GUIDE", size=11, font=2, color=PUMPKIN)
    p.text(64, 240, "The Art of", size=44, font=2, color=INK)
    p.text(64, 292, "Reading", size=44, font=2, color=INK)
    p.text(66, 366, "Attention, notes and the quiet craft of\nstaying with a difficult page.", size=14, font=3, color=MUTED)
    p.rect(64, 470, 250, 130, WHITE)
    p.stroke_rect(64, 470, 250, 130, (0.906, 0.855, 0.776), 1.0)
    p.text(84, 500, "IN THIS BOOK", size=9, font=2, color=PUMPKIN)
    p.text(84, 524, "1  The reading posture\n2  Marking what matters\n3  Notes that talk back\n4  Returning to a page", size=11, font=1, color=INK, leading=1.7)
    p.text(64, 740, "PULP LIBRARY  ·  2026", size=9, font=2, color=MUTED)
    # Content pages
    chapters = [
        ("01", "The reading posture", "Before the first page, decide what kind of attention this book deserves. A textbook asks for a desk; a novel asks for a chair by the window; a manual asks for a pencil and a short list of questions."),
        ("02", "Marking what matters", "A margin is not a transcript. The best marks are small: a bracket, a star, a single word in your own voice. They should make the page easier to find again, not harder to read."),
        ("03", "Notes that talk back", "A note is useful when it disagrees. Copy the claim, then add what you think is missing. Future you will thank present you for the argument, not the summary."),
        ("04", "Returning to a page", "Re-reading is not repetition; it is comparison. Open the old note first, then the page. What changed in you is often the most interesting thing on the paper."),
        ("05", "A small practice", "Choose one chapter this week. Read it twice: once quickly for the shape, once slowly with a pen. Write three sentences afterwards, without looking. That is the whole method."),
    ]
    for idx, (num, title, body) in enumerate(chapters, start=2):
        p = pdf.new_page()
        add_page_furniture(p, pdf, idx, total, "The Art of Reading")
        p.rect(48, 100, 64, 64, PUMPKIN if idx % 2 == 0 else VIOLET)
        p.text(64, 141, num, size=24, font=2, color=WHITE)
        p.text(128, 122, title, size=24, font=2, color=INK)
        p.line(128, 160, 360, 160, AMBER, 2.0)
        p.text(48, 220, body + "\n\n" + LOREM, size=11.5, font=3, color=INK, leading=1.62, max_width=pdf.w - 96)
        if idx in (3, 5):
            p.rect(48, 560, pdf.w - 96, 112, WHITE)
            p.stroke_rect(48, 560, pdf.w - 96, 112, (0.906, 0.855, 0.776), 1.0)
            p.rect(48, 560, 6, 112, PUMPKIN)
            p.text(72, 592, "A good reader slows down at the right moment,\nasks questions, and lets the argument unfold.", size=14, font=3, color=INK, leading=1.5)
        p.circle(70, 700, 22, AMBER, alpha=0.5)
        p.circle(104, 706, 14, BERRY, alpha=0.4)
        p.circle(132, 694, 9, TEAL, alpha=0.5)
    return pdf.build(title="The Art of Reading", author="Amin", subject="Reading practice")


def make_design_systems() -> bytes:
    pdf = Pdf()
    total = 5
    p = pdf.new_page()
    p.rect(0, 0, pdf.w, pdf.h, NIGHT)
    p.circle(480, 150, 140, PUMPKIN, alpha=0.9)
    p.circle(430, 240, 90, AMBER, alpha=0.75)
    p.rect(56, 120, 56, 7, AMBER)
    p.text(56, 160, "Pulp Design", size=42, font=2, color=WHITE)
    p.text(56, 210, "Systems", size=42, font=2, color=WHITE)
    p.text(58, 280, "Warm paper, clear ink, motion with meaning.", size=14, font=3, color=(0.85, 0.8, 0.72))
    swatches = [PUMPKIN, AMBER, BERRY, TEAL, VIOLET]
    for i, c in enumerate(swatches):
        p.rect(56 + i * 96, 380, 80, 80, c)
        p.text(56 + i * 96, 478, ["pumpkin", "amber", "berry", "teal", "violet"][i], size=9, font=4, color=(0.85, 0.8, 0.72))
    p.text(56, 560, "Type scale", size=18, font=2, color=WHITE)
    p.text(56, 600, "Display 34  /  Title 24  /  Body 15", size=15, font=1, color=(0.9, 0.86, 0.78))
    p.text(56, 630, "Persian first, English alongside.", size=13, font=3, color=(0.75, 0.7, 0.62))
    # Page 2: colour
    p = pdf.new_page()
    add_page_furniture(p, pdf, 2, total, "Pulp Design Systems")
    p.text(48, 104, "Colour is a feeling, not a decoration", size=22, font=2, color=INK)
    p.text(48, 150, "Each hue has a job: pumpkin for action, amber for warmth, berry for care, teal for success and violet for study.", size=11.5, font=3, color=INK, max_width=pdf.w - 96)
    palette = [("Pumpkin", "#E0661B", PUMPKIN), ("Amber", "#F2A541", AMBER), ("Berry", "#C2456A", BERRY), ("Teal", "#1F7A6D", TEAL), ("Violet", "#6C4BD9", VIOLET), ("Ink", "#241A10", INK)]
    for i, (name, hexv, c) in enumerate(palette):
        col = i % 3
        row = i // 3
        x = 48 + col * 172
        top = 240 + row * 150
        p.rect(x, top, 152, 92, c)
        p.text(x, top + 110, name, size=12, font=2, color=INK)
        p.text(x, top + 128, hexv, size=10, font=4, color=MUTED)
    p.text(48, 590, "Motion rules", size=18, font=2, color=INK)
    p.text(48, 622, "Press: scale 0.96 with a spring.\nEntrance: rise 24 px, fade, 40 ms stagger.\nSheets: spring from the bottom edge.", size=12, font=3, color=INK, leading=1.7)
    # Page 3: components
    p = pdf.new_page()
    add_page_furniture(p, pdf, 3, total, "Pulp Design Systems")
    p.text(48, 104, "Components with depth", size=22, font=2, color=INK)
    cards = [("Continue reading", PUMPKIN, AMBER), ("Library shelf", TEAL, (0.35, 0.68, 0.62)), ("Study cards", VIOLET, (0.62, 0.52, 0.95))]
    for i, (title, c1, c2) in enumerate(cards):
        top = 160 + i * 150
        p.rect(48, top, pdf.w - 96, 124, c1)
        p.rect(48 + (pdf.w - 96) - 120, top, 120, 124, c2)
        p.text(74, top + 52, title, size=18, font=2, color=WHITE)
        p.text(74, top + 82, "Real content, real previews, spring feedback.", size=10.5, font=1, color=WHITE)
        p.rect(74, top + 98, 120, 8, WHITE, alpha=0.4)
        p.rect(74, top + 98, 72, 8, WHITE)
    p.text(48, 640, "Nothing static: every card has a resting state and a living detail.", size=11.5, font=3, color=MUTED)
    # Page 4: reader themes
    p = pdf.new_page()
    add_page_furniture(p, pdf, 4, total, "Pulp Design Systems")
    p.text(48, 104, "Four reading rooms", size=22, font=2, color=INK)
    rooms = [("Paper", (0.98, 0.953, 0.906), INK), ("Sepia", (0.957, 0.902, 0.792), (0.227, 0.165, 0.094)), ("Night", (0.118, 0.102, 0.086), (0.953, 0.914, 0.855)), ("AMOLED", (0.0, 0.0, 0.0), (0.953, 0.914, 0.855))]
    for i, (name, bg, fg) in enumerate(rooms):
        x = 48 + (i % 2) * 258
        top = 160 + (i // 2) * 250
        p.rect(x, top, 236, 210, bg)
        p.stroke_rect(x, top, 236, 210, (0.6, 0.55, 0.5), 1.0)
        p.text(x + 20, top + 40, name, size=20, font=2, color=fg)
        p.text(x + 20, top + 76, "A quiet page for long reading.\nWarm contrast, soft edges.\nTuned for small screens.", size=10.5, font=3, color=fg, leading=1.7)
        p.rect(x + 20, top + 160, 100, 5, PUMPKIN)
    p.text(48, 700, "Comfort filters blend smoothly: Normal, Night soft, Invert, Grayscale, Sepia.", size=11, font=3, color=MUTED)
    # Page 5: checklist
    p = pdf.new_page()
    add_page_furniture(p, pdf, 5, total, "Pulp Design Systems")
    p.text(48, 104, "The delight checklist", size=22, font=2, color=INK)
    items = [
        "Every screen has an entrance and a living detail.",
        "Touch answers with a spring, never a flat fade.",
        "The book cover travels into the reader.",
        "Progress moves with a soft shimmer and real numbers.",
        "Palette changes feel like a dimmer, not a switch.",
        "Persian is first-class: RTL, digits, typography.",
        "Motion steps down on weak phones, never the joy.",
    ]
    for i, item in enumerate(items):
        top = 170 + i * 62
        p.circle(66, top + 10, 13, PUMPKIN if i % 2 == 0 else TEAL)
        p.line(59, top + 10, 64, top + 16, WHITE, 2.0)
        p.line(64, top + 16, 73, top + 4, WHITE, 2.0)
        p.text(96, top + 16, item, size=13, font=3, color=INK)
        p.line(48, top + 40, pdf.w - 48, top + 40, (0.906, 0.855, 0.776), 0.6)
    return pdf.build(title="Pulp Design Systems", author="Pumpkin Labs", subject="Design language")


def make_algorithms() -> bytes:
    pdf = Pdf()
    total = 5
    p = pdf.new_page()
    p.rect(0, 0, pdf.w, pdf.h, (0.957, 0.965, 0.98))
    p.rect(0, 0, pdf.w, 240, (0.09, 0.12, 0.2))
    p.text(56, 120, "Algorithms", size=40, font=2, color=WHITE)
    p.text(56, 172, "Notes & Patterns", size=22, font=4, color=(0.55, 0.75, 1.0))
    p.text(56, 300, "A compact field guide to the ideas that keep coming back:\nsearching, sorting, graphs, dynamic programming and the\nhabit of proving that a loop ends.", size=13, font=3, color=INK, leading=1.6)
    p.rect(56, 420, pdf.w - 112, 150, (0.09, 0.12, 0.2))
    p.text(76, 452, "def binary_search(xs, target):", size=11, font=4, color=(0.85, 0.9, 1.0))
    p.text(76, 476, "    lo, hi = 0, len(xs) - 1", size=11, font=4, color=(0.85, 0.9, 1.0))
    p.text(76, 500, "    while lo <= hi:", size=11, font=4, color=(0.85, 0.9, 1.0))
    p.text(76, 524, "        mid = (lo + hi) // 2", size=11, font=4, color=(0.85, 0.9, 1.0))
    p.text(76, 548, "        ...", size=11, font=4, color=(0.55, 0.75, 1.0))
    topics = [("01", "Binary search", "Halve the range each step; O(log n)."), ("02", "Two pointers", "Move both ends toward the answer."), ("03", "Graph BFS", "Shortest path on unweighted graphs."), ("04", "Dynamic programming", "Remember subproblems, not answers.")]
    for i, (num, name, desc) in enumerate(topics):
        top = 600 + i * 42
        p.text(56, top, num, size=12, font=4, color=PUMPKIN)
        p.text(96, top, name, size=13, font=2, color=INK)
        p.text(260, top, desc, size=11, font=3, color=MUTED)
    for page_no in range(2, total + 1):
        p = pdf.new_page()
        p.rect(0, 0, pdf.w, pdf.h, (0.957, 0.965, 0.98))
        p.rect(0, 0, pdf.w, 14, (0.09, 0.12, 0.2))
        p.text(48, 70, ["Binary search", "Two pointers", "Graph BFS", "Dynamic programming"][page_no - 2], size=24, font=2, color=(0.09, 0.12, 0.2))
        p.text(48, 100, f"Chapter {page_no - 1}", size=10, font=4, color=PUMPKIN)
        body = LOREM if page_no % 2 == 0 else "An invariant is a sentence that stays true before and after every iteration. Write it down before writing the loop; when the loop ends, the invariant plus the exit condition should hand you the answer."
        p.text(48, 150, body, size=12, font=3, color=INK, leading=1.65, max_width=pdf.w - 96)
        p.rect(48, 420, pdf.w - 96, 170, (0.09, 0.12, 0.2))
        p.text(68, 454, "while (lo <= hi) {", size=12, font=4, color=(0.85, 0.9, 1.0))
        p.text(68, 480, "    mid = (lo + hi) / 2", size=12, font=4, color=(0.85, 0.9, 1.0))
        p.text(68, 506, "    if (xs[mid] == target) return mid", size=12, font=4, color=(0.85, 0.9, 1.0))
        p.text(68, 532, "    ...", size=12, font=4, color=(0.55, 0.75, 1.0))
        p.text(68, 558, "}", size=12, font=4, color=(0.85, 0.9, 1.0))
        for i in range(4):
            p.rect(48 + i * 128, 640, 112, 60, [PUMPKIN, AMBER, TEAL, VIOLET][i], alpha=0.85)
            p.text(64 + i * 128, 676, f"O(n)", size=13, font=2, color=WHITE)
        p.text(48, pdf.h - 46, f"{page_no} / {total}", size=9, font=4, color=MUTED)
    return pdf.build(title="Algorithms Notes", author="Sara", subject="Computer science")


def make_persian_typography() -> bytes:
    pdf = Pdf()
    total = 4
    p = pdf.new_page()
    p.rect(0, 0, pdf.w, pdf.h, (0.984, 0.953, 0.906))
    p.rect(0, 0, pdf.w, 26, TEAL)
    p.rect(0, pdf.h - 26, pdf.w, 26, PUMPKIN)
    p.circle(300, 330, 160, AMBER, alpha=0.35)
    p.circle(300, 330, 110, BERRY, alpha=0.22)
    p.text(60, 120, "PERSIAN TYPOGRAPHY", size=10, font=2, color=TEAL)
    p.text(60, 190, "Persian", size=46, font=2, color=INK)
    p.text(60, 246, "Typography", size=46, font=2, color=INK)
    p.text(62, 320, "Rhythm, joining and the art of the\nright line height.", size=15, font=3, color=MUTED)
    p.rect(60, 430, 220, 80, WHITE)
    p.stroke_rect(60, 430, 220, 80, (0.906, 0.855, 0.776), 1.0)
    p.text(78, 462, "RTL first. Digits in Persian.", size=12, font=2, color=INK)
    p.text(78, 486, "Line height 1.55 for comfort.", size=11, font=3, color=MUTED)
    p.text(60, 740, "PULP LIBRARY  ·  2026", size=9, font=2, color=MUTED)
    for page_no in range(2, total + 1):
        p = pdf.new_page()
        p.rect(0, 0, pdf.w, pdf.h, PAPER)
        p.rect(0, 0, pdf.w, 12, TEAL)
        p.text(pdf.w - 96, 70, f"{page_no} / {total}", size=10, font=2, color=MUTED)
        p.text(48, 110, ["Right to left", "Joining forms", "A calm page"][page_no - 2], size=24, font=2, color=INK)
        p.line(48, 146, 300, 146, PUMPKIN, 2.0)
        p.text(48, 200, LOREM, size=12, font=3, color=INK, leading=1.7, max_width=pdf.w - 96)
        p.rect(pdf.w - 150, 420, 102, 150, [PUMPKIN, TEAL, VIOLET][page_no - 2], alpha=0.85)
        p.circle(120, 520, 56, AMBER, alpha=0.5)
        p.circle(170, 560, 34, BERRY, alpha=0.4)
        p.text(48, 660, "Mirror the layout, not only the words: arrows, progress and swipe directions all flip.", size=11.5, font=3, color=MUTED, max_width=pdf.w - 96)
    return pdf.build(title="مبانی مطالعهٔ مؤثر", author="امین", subject="تایپوگرافی فارسی")


def make_legacy_book() -> bytes:
    pdf = Pdf()
    total = 3
    for page_no in range(1, total + 1):
        p = pdf.new_page()
        p.rect(0, 0, pdf.w, pdf.h, (0.984, 0.953, 0.906))
        p.rect(48, 48, 80, 10, PUMPKIN)
        p.text(48, 100, "My Old Pulp Book" if page_no == 1 else f"Chapter {page_no - 1}", size=28, font=2, color=INK)
        p.text(48, 170, LOREM, size=12.5, font=3, color=INK, leading=1.7, max_width=pdf.w - 96)
        p.rect(48, 560, pdf.w - 96, 150, WHITE)
        p.stroke_rect(48, 560, pdf.w - 96, 150, (0.906, 0.855, 0.776), 1.0)
        p.text(70, 600, "This book was imported by Pulp 0.6.", size=14, font=3, color=INK)
        p.text(70, 634, "After upgrading, its progress, bookmark and", size=14, font=3, color=INK)
        p.text(70, 668, "handwritten ink annotation must still be here.", size=14, font=3, color=INK)
        p.text(48, pdf.h - 46, f"{page_no} / {total}", size=9, font=2, color=MUTED)
    return pdf.build(title="My Old Pulp Book", author="Pulp 0.6", subject="Migration fixture")


def write_png_gradient(path: Path, width: int = 360, height: int = 520) -> None:
    """Minimal PNG writer: a warm gradient cover with a pumpkin band (for the legacy fixture)."""
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        t = y / (height - 1)
        for x in range(width):
            if 40 <= y < 110:
                r, g, b = 224, 102, 27
            elif 140 <= y < 150 and 40 <= x < 220:
                r, g, b = 36, 26, 16
            else:
                r = int(250 - 18 * t)
                g = int(243 - 24 * t)
                b = int(231 - 36 * t)
            raw += bytes((r, g, b))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return len(data).to_bytes(4, "big") + tag + data + (zlib.crc32(tag + data) & 0xFFFFFFFF).to_bytes(4, "big")

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", width.to_bytes(4, "big") + height.to_bytes(4, "big") + bytes((8, 2, 0, 0, 0)))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def png_bytes(width: int = 320, height: int = 200) -> bytes:
    """Small warm illustration used inside the reflowable samples."""
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        t = y / (height - 1)
        for x in range(width):
            if y < 34:
                r, g, b = 224, 102, 27
            elif 54 <= y < 128 and 36 <= x < width - 36:
                r, g, b = 255, 251, 243
            else:
                r = int(250 - 24 * t)
                g = int(241 - 30 * t)
                b = int(226 - 42 * t)
            raw += bytes((r, g, b))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return len(data).to_bytes(4, "big") + tag + data + (zlib.crc32(tag + data) & 0xFFFFFFFF).to_bytes(4, "big")

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", width.to_bytes(4, "big") + height.to_bytes(4, "big") + bytes((8, 2, 0, 0, 0)))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    return png


def make_reflow_epub() -> bytes:
    import io
    import zipfile

    figure = png_bytes()
    ch1 = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Reflow Book</title></head><body>
<h1>Reading Without Fixed Pages</h1>
<p>This EPUB is extracted entirely by the Rust core and laid out by the reflow reader: paragraphs, headings, quotes and images all flow to fit the screen.</p>
<h2>Why reflow matters</h2>
<p>On a phone, a fixed page is either too small or cut off. Reflow keeps the text at a comfortable size while the same chapter structure, bookmarks and progress survive between sessions.</p>
<blockquote>Typography is the craft of endowing human language with a durable visual form.</blockquote>
<img src="images/figure.png" alt="Warm figure"/>
<p>The figure above travels with the document and is decoded off the main thread so scrolling never stutters.</p>
</body></html>"""
    ch2 = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>فصل دوم</title></head><body>
<h1>فصل دوم: خواندن فارسی</h1>
<p>متن فارسی در خوانندهٔ ری‌فلو از راست به چپ چیده می‌شود و اندازهٔ قلم، فاصلهٔ خطوط و تم مطالعه از همان تنظیمات خوانندهٔ پی‌دی‌اف پیروی می‌کند.</p>
<p>هر بخش می‌تواند تصویر، نقل‌قول و سرفصل داشته باشد؛ همه در هستهٔ Rust استخراج می‌شوند و در کوتاه‌ترین زمان آمادهٔ نمایش‌اند.</p>
<ul><li>فهرست فصل‌ها با یک لمس</li><li>نشانک و ادامهٔ خواندن از همان فصل</li><li>سه قلم و چهار تم مطالعه</li></ul>
</body></html>"""
    opf = """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Reflow Book</dc:title><dc:creator>Pulp Samples</dc:creator><dc:language>en</dc:language></metadata>
<manifest>
<item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
<item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
<item id="img" href="images/figure.png" media-type="image/png"/>
</manifest>
<spine><itemref idref="c1"/><itemref idref="c2"/></spine>
</package>"""
    container = """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        z.writestr(_fixed_info("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        for name, data in (
            ("META-INF/container.xml", container),
            ("OEBPS/content.opf", opf),
            ("OEBPS/text/ch1.xhtml", ch1),
            ("OEBPS/text/ch2.xhtml", ch2),
        ):
            z.writestr(_fixed_info(name), data, compress_type=zipfile.ZIP_DEFLATED)
        z.writestr(_fixed_info("OEBPS/images/figure.png"), figure, compress_type=zipfile.ZIP_DEFLATED)
    return buf.getvalue()


def make_reflow_fb2() -> bytes:
    return """<?xml version="1.0" encoding="utf-8"?>
<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
<description><title-info><book-title>Reflow Fiction</book-title><author><first-name>Sara</first-name><last-name>Ahmadi</last-name></author><lang>en</lang></title-info></description>
<body>
<section><title><p>Chapter One</p></title>
<p>The train left the station before sunrise, carrying three letters and one very tired librarian.</p>
<p>She opened the first envelope and read the same sentence twice: every book is a door that opens inward.</p>
<subtitle>An aside</subtitle>
<p>Outside, the fields moved like pages turning in a steady wind.</p>
</section>
<section><title><p>Chapter Two</p></title>
<p>By noon the city appeared, stacked in warm layers of brick and glass.</p>
<p>She stepped down with the letters still unread, certain the answer was waiting in the next chapter.</p>
</section>
</body>
</FictionBook>""".encode("utf-8")


def make_reflow_samples() -> dict[str, bytes]:
    md = """# Reflow Markdown Notes

A Markdown file opens in Pulp's reflow reader with its headings, lists, quotes and code intact.

## How it works

- Headings become chapter markers
- Paragraphs reflow to any screen width
- Lists keep their nesting

> Good tools disappear while you read.

```
cargo test -p pulp-core
```

### Persian note

متن فارسی در همان صفحه با چیدمان راست‌به‌چپ نمایش داده می‌شود.
"""
    html = """<!doctype html>
<html><head><meta charset="utf-8"><title>Reflow Guide</title></head><body>
<h1>Reflow Guide</h1>
<p>This HTML document is parsed by the Rust core: tags are stripped, entities decoded and structure preserved as headings, paragraphs, lists and quotes.</p>
<h2>What survives import</h2>
<ul><li>Headings and paragraphs</li><li>Quotes and lists</li><li>Inline images</li></ul>
<img src="figure.png" alt="Guide figure"/>
<blockquote>Reading is a conversation between text and layout.</blockquote>
<h2>Persian</h2>
<p>این سند اچ‌تی‌ام‌ال هم بدون مرورگر و کاملاً آفلاین باز می‌شود.</p>
</body></html>"""
    rtf = (
        r"{\rtf1\ansi\deff0{\fonttbl{\f0 Georgia;}}"
        r"\pard\fs30 Reflow Letter\par"
        r"\fs24 First paragraph with \b bold\b0  and \i italic\i0  words, plus an accent: caf\'e9.\par"
        r"Second paragraph with Persian text: \u1601?\u1585?\u1587?\u1740?.\par"
        r"\u8220?A quoted line sits in its own paragraph.\u8221?\par}"
    )
    txt = (
        "Reflow Plain Text\n\n"
        "This plain text file is split into paragraphs at blank lines and rendered by the reflow reader.\n\n"
        "Long paragraphs wrap to the screen width, and the type size, theme and typeface can be changed at any time.\n\n"
        "متن سادهٔ فارسی هم در همین خواننده با چیدمان درست نمایش داده می‌شود.\n"
    )
    return {
        "Reflow Book.epub": make_reflow_epub(),
        "Reflow Fiction.fb2": make_reflow_fb2(),
        "Reflow Guide.html": html.encode("utf-8"),
        "Reflow Notes.md": md.encode("utf-8"),
        "Reflow Letter.rtf": rtf.encode("latin-1"),
        "Reflow Plain.txt": txt.encode("utf-8"),
    }


def _fixed_info(name: str):
    import zipfile

    info = zipfile.ZipInfo(name, date_time=(2027, 1, 1, 0, 0, 0))
    return info


def _zip_bytes(entries: list[tuple[str, bytes]], stored_first: tuple[str, bytes] | None = None) -> bytes:
    import io
    import zipfile

    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        if stored_first is not None:
            z.writestr(_fixed_info(stored_first[0]), stored_first[1], compress_type=zipfile.ZIP_STORED)
        for name, data in entries:
            z.writestr(_fixed_info(name), data, compress_type=zipfile.ZIP_DEFLATED)
    return buf.getvalue()


def make_office_samples() -> dict[str, bytes]:
    figure = png_bytes()
    docx_doc = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<w:body>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Office Report</w:t></w:r></w:p>
<w:p><w:r><w:t>Word documents open in Pulp's reflow reader with headings, paragraphs, lists, tables and images extracted by the Rust core.</w:t></w:r></w:p>
<w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Highlights</w:t></w:r></w:p>
<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:pPr></w:pPr><w:r><w:t>Tables render as real grids</w:t></w:r></w:p>
<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:pPr></w:pPr><w:r><w:t>Images travel with the document</w:t></w:r></w:p>
<w:tbl>
<w:tr><w:tc><w:p><w:r><w:t>Metric</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Value</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Note</w:t></w:r></w:p></w:tc></w:tr>
<w:tr><w:tc><w:p><w:r><w:t>Cold start</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>2.3 s</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Emulator</w:t></w:r></w:p></w:tc></w:tr>
<w:tr><w:tc><w:p><w:r><w:t>APK size</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>8.1 MB</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>arm64 release</w:t></w:r></w:p></w:tc></w:tr>
<w:tr><w:tc><w:p><w:r><w:t>RAM</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>71 MB</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>100-page PDF</w:t></w:r></w:p></w:tc></w:tr>
</w:tbl>
<w:p><w:r><w:drawing><a:blip r:embed="rId5"/></w:drawing></w:r></w:p>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Second Chapter</w:t></w:r></w:p>
<w:p><w:r><w:t>Everything stays on the device: no network permission, no telemetry and originals are never modified.</w:t></w:r></w:p>
</w:body></w:document>"""
    docx_rels = """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/chart.png"/></Relationships>"""
    docx_core = """<?xml version="1.0" encoding="UTF-8"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Office Report</dc:title><dc:creator>Pulp Samples</dc:creator></cp:coreProperties>"""
    docx = _zip_bytes([
        ("word/document.xml", docx_doc.encode("utf-8")),
        ("word/_rels/document.xml.rels", docx_rels.encode("utf-8")),
        ("docProps/core.xml", docx_core.encode("utf-8")),
        ("word/media/chart.png", figure),
    ])

    odt_content = """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0" xmlns:xlink="http://www.w3.org/1999/xlink">
<office:body><office:text>
<text:h text:outline-level="1">Open Document Notes</text:h>
<text:p>OpenDocument text files use the same reflow reader: headings, lists, tables and images are all extracted offline.</text:p>
<text:list><text:list-item><text:p>Fully offline extraction</text:p></text:list-item><text:list-item><text:p>Tables with real cells</text:p></text:list-item></text:list>
<table:table table:name="Plan">
<table:table-row><table:table-cell><text:p>Stage</text:p></table:table-cell><table:table-cell><text:p>Status</text:p></table:table-cell></table:table-row>
<table:table-row><table:table-cell><text:p>Stage 04</text:p></table:table-cell><table:table-cell><text:p>Reflow formats</text:p></table:table-cell></table:table-row>
<table:table-row><table:table-cell><text:p>Stage 05</text:p></table:table-cell><table:table-cell><text:p>Office documents</text:p></table:table-cell></table:table-row>
</table:table>
<text:p>Image below:</text:p>
<draw:image xlink:href="Pictures/pic.png"/>
<text:p>متن فارسی در سند اداری هم درست نمایش داده می‌شود.</text:p>
</office:text></office:body></office:document-content>"""
    odt_meta = """<?xml version="1.0" encoding="UTF-8"?>
<office:document-meta xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><office:meta><dc:title>Office Notes</dc:title><dc:creator>Pulp Samples</dc:creator></office:meta></office:document-meta>"""
    odt = _zip_bytes(
        [("content.xml", odt_content.encode("utf-8")), ("meta.xml", odt_meta.encode("utf-8")), ("Pictures/pic.png", figure)],
        stored_first=("mimetype", b"application/vnd.oasis.opendocument.text"),
    )

    shared_items = ["Item", "Cost (USD)", "Design review", "Typography audit", "Rust core", "Reader polish", "Index work", "Release notes"]
    shared_xml = "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"%d\" uniqueCount=\"%d\">%s</sst>" % (
        len(shared_items),
        len(shared_items),
        "".join(f"<si><t>{item}</t></si>" for item in shared_items),
    )
    rows = ['<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c></row>']
    values = [
        ("Typography audit", 120.5, "Done"),
        ("Rust core", 480, "In progress"),
        ("Reader polish", 95.25, "Next"),
        ("Index work", 210, "Planned"),
        ("Release notes", 35, "Planned"),
    ]
    for idx, (name, cost, note) in enumerate(values, start=2):
        note_idx = shared_items.index(note) if note in shared_items else None
        note_cell = f'<c r="C{idx}" t="s"><v>{note_idx}</v></c>' if note_idx is not None else f'<c r="C{idx}" t="inlineStr"><is><t>{note}</t></is></c>'
        rows.append(
            f'<row r="{idx}"><c r="A{idx}" t="inlineStr"><is><t>{name}</t></is></c><c r="B{idx}"><v>{cost}</v></c>{note_cell}</row>'
        )
    for idx in range(7, 46):
        rows.append(
            f'<row r="{idx}"><c r="A{idx}" t="inlineStr"><is><t>Task {idx - 6}</t></is></c><c r="B{idx}"><v>{idx * 10}</v></c><c r="C{idx}" t="inlineStr"><is><t>Queued</t></is></c></row>'
        )
    sheet1 = '<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>%s</sheetData></worksheet>' % "".join(rows)
    sheet2 = '<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Notes</t></is></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>Second sheet of the workbook</t></is></c></row></sheetData></worksheet>'
    xlsx_workbook = '<?xml version="1.0" encoding="UTF-8"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Budget" sheetId="1" r:id="rId1"/><sheet name="Notes" sheetId="2" r:id="rId2"/></sheets></workbook>'
    xlsx_rels = '<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="worksheet" Target="worksheets/sheet2.xml"/></Relationships>'
    xlsx_core = """<?xml version="1.0" encoding="UTF-8"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Office Budget</dc:title></cp:coreProperties>"""
    xlsx = _zip_bytes([
        ("xl/workbook.xml", xlsx_workbook.encode("utf-8")),
        ("xl/_rels/workbook.xml.rels", xlsx_rels.encode("utf-8")),
        ("xl/sharedStrings.xml", shared_xml.encode("utf-8")),
        ("xl/worksheets/sheet1.xml", sheet1.encode("utf-8")),
        ("xl/worksheets/sheet2.xml", sheet2.encode("utf-8")),
        ("docProps/core.xml", xlsx_core.encode("utf-8")),
    ])

    ods_rows = ['<table:table-row><table:table-cell office:value-type="string"><text:p>Month</text:p></table:table-cell><table:table-cell office:value-type="string"><text:p>Readers</text:p></table:table-cell><table:table-cell office:value-type="string"><text:p>Trend</text:p></table:table-cell></table:table-row>']
    months = ["Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar", "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand"]
    for idx, month in enumerate(months):
        readers = 120 + idx * 15
        trend = "Up" if idx % 2 == 0 else "Steady"
        ods_rows.append(
            f'<table:table-row><table:table-cell office:value-type="string"><text:p>{month}</text:p></table:table-cell><table:table-cell office:value-type="float" office:value="{readers}"><text:p>{readers}</text:p></table:table-cell><table:table-cell office:value-type="string"><text:p>{trend}</text:p></table:table-cell></table:table-row>'
        )
    ods_content = """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
<office:body><office:spreadsheet><table:table table:name="Stats">%s</table:table></office:spreadsheet></office:body></office:document-content>""" % "".join(ods_rows)
    ods_meta = """<?xml version="1.0" encoding="UTF-8"?><office:document-meta xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><office:meta><dc:title>Office Stats</dc:title></office:meta></office:document-meta>"""
    ods = _zip_bytes(
        [("content.xml", ods_content.encode("utf-8")), ("meta.xml", ods_meta.encode("utf-8"))],
        stored_first=("mimetype", b"application/vnd.oasis.opendocument.spreadsheet"),
    )

    def pptx_slide(title: str, body: list[str]) -> bytes:
        body_xml = "".join(f"<a:p><a:r><a:t>{line}</a:t></a:r></a:p>" for line in body)
        return (
            '<?xml version="1.0" encoding="UTF-8"?><p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree>'
            f'<p:sp><p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>{title}</a:t></a:r></a:p></p:txBody></p:sp>'
            f'<p:sp><p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr><p:txBody>{body_xml}</p:txBody></p:sp>'
            "</p:spTree></p:cSld></p:sld>"
        ).encode("utf-8")

    pptx_presentation = '<?xml version="1.0" encoding="UTF-8"?><p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldIdLst><p:sldId id="256" r:id="rId2"/><p:sldId id="257" r:id="rId3"/><p:sldId id="258" r:id="rId4"/></p:sldIdLst></p:presentation>'
    pptx_rels = '<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId2" Type="slide" Target="slides/slide1.xml"/><Relationship Id="rId3" Type="slide" Target="slides/slide2.xml"/><Relationship Id="rId4" Type="slide" Target="slides/slide3.xml"/></Relationships>'
    pptx_core = """<?xml version="1.0" encoding="UTF-8"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Office Deck</dc:title><dc:creator>Pulp Samples</dc:creator></cp:coreProperties>"""
    pptx = _zip_bytes([
        ("ppt/presentation.xml", pptx_presentation.encode("utf-8")),
        ("ppt/_rels/presentation.xml.rels", pptx_rels.encode("utf-8")),
        ("ppt/slides/slide1.xml", pptx_slide("Pulp in three slides", ["One core in Rust", "One calm interface", "Everything offline"])),
        ("ppt/slides/slide2.xml", pptx_slide("What opens now", ["PDF with annotations", "EPUB, FB2, MOBI, TXT, MD, HTML, RTF", "DOCX, ODT, XLSX, ODS, CSV, PPTX, ODP"])),
        ("ppt/slides/slide3.xml", pptx_slide("Thank you", ["Questions and feedback welcome"])),
        ("docProps/core.xml", pptx_core.encode("utf-8")),
    ])

    odp_content = """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:presentation="urn:oasis:names:tc:opendocument:xmlns:presentation:1.0">
<office:body><office:presentation>
<draw:page draw:name="Page1"><text:h text:outline-level="1">Slide Deck</text:h><text:p>OpenDocument presentations render as clean slides</text:p><text:p>Navigation stays smooth with the pager</text:p></draw:page>
<draw:page draw:name="Page2"><text:h text:outline-level="1">Offline by design</text:h><text:p>No network permission</text:p><text:p>No telemetry</text:p></draw:page>
</office:presentation></office:body></office:document-content>"""
    odp_meta = """<?xml version="1.0" encoding="UTF-8"?><office:document-meta xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><office:meta><dc:title>Office Slides</dc:title><dc:creator>Pulp Samples</dc:creator></office:meta></office:document-meta>"""
    odp = _zip_bytes(
        [("content.xml", odp_content.encode("utf-8")), ("meta.xml", odp_meta.encode("utf-8"))],
        stored_first=("mimetype", b"application/vnd.oasis.opendocument.presentation"),
    )

    csv_text = (
        "Book,Format,Chapters,Note\n"
        "The Art of Reading,PDF,6,Annotated sample\n"
        "Reflow Book,EPUB,2,\"Images, quotes and Persian\"\n"
        "Reflow Notes,Markdown,1,\"Lists, code and \"\"quotes\"\"\"\n"
        "Office Report,DOCX,2,Tables and images\n"
        "Office Budget,XLSX,2,45 rows in the first sheet\n"
    )
    tsv_text = "Stage\tName\tStatus\n04\tReflow formats\tDone\n05\tOffice documents\tDone\n06\tImages and comics\tNext\n"

    return {
        "Office Report.docx": docx,
        "Office Notes.odt": odt,
        "Office Budget.xlsx": xlsx,
        "Office Stats.ods": ods,
        "Office Deck.pptx": pptx,
        "Office Slides.odp": odp,
        "Office Data.csv": csv_text.encode("utf-8"),
        "Office Tsv.tsv": tsv_text.encode("utf-8"),
    }


DIGIT_GLYPHS = {
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00010", "00100", "01000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "4": ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    "6": ["00110", "01000", "10000", "11110", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    "8": ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "00010", "01100"],
}


def encode_png_rgb(width: int, height: int, pixels: bytes) -> bytes:
    stride = width * 3
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        raw += pixels[y * stride:(y + 1) * stride]

    def chunk(tag: bytes, data: bytes) -> bytes:
        return len(data).to_bytes(4, "big") + tag + data + (zlib.crc32(tag + data) & 0xFFFFFFFF).to_bytes(4, "big")

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", width.to_bytes(4, "big") + height.to_bytes(4, "big") + bytes((8, 2, 0, 0, 0)))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 6))
    png += chunk(b"IEND", b"")
    return png


def make_photo_png(width: int = 900, height: int = 1200) -> bytes:
    """Warm landscape illustration used by the image viewer evidence."""
    import math

    pixels = bytearray(width * height * 3)
    horizon = int(height * 0.58)
    sun_x, sun_y, sun_r = int(width * 0.68), int(height * 0.30), int(width * 0.16)
    for y in range(height):
        if y < horizon:
            k = y / horizon
            r, g, b = int(247 - 30 * k), int(214 - 20 * k), int(186 + 40 * k)
        else:
            k = (y - horizon) / (height - horizon)
            r, g, b = int(196 - 60 * k), int(120 - 40 * k), int(84 - 30 * k)
        row = y * width * 3
        for x in range(width):
            rr, gg, bb = r, g, b
            dx, dy = x - sun_x, y - sun_y
            if dx * dx + dy * dy < sun_r * sun_r:
                rr, gg, bb = 252, 166, 88
            ridge1 = int(height * 0.62 + 90 * math.sin(x / width * math.pi * 1.6 + 0.4))
            ridge2 = int(height * 0.72 + 70 * math.sin(x / width * math.pi * 2.1 + 2.0))
            if y > ridge1:
                rr, gg, bb = 168, 96, 66
            if y > ridge2:
                rr, gg, bb = 120, 66, 48
            grain = ((x * 73856093) ^ (y * 19349663)) & 0x0F
            i = row + x * 3
            pixels[i] = max(0, rr - grain)
            pixels[i + 1] = max(0, gg - grain)
            pixels[i + 2] = max(0, bb - grain)
    return encode_png_rgb(width, height, bytes(pixels))


def make_page_png(number: int, width: int = 600, height: int = 900) -> bytes:
    """A comic page with a large printed page number."""
    palettes = [
        ((250, 244, 232), (224, 102, 27), (36, 26, 16)),
        ((243, 232, 214), (88, 132, 120), (36, 26, 16)),
        ((238, 228, 240), (156, 96, 132), (36, 26, 16)),
    ]
    background, accent, ink = palettes[(number - 1) % len(palettes)]
    pixels = bytearray(width * height * 3)
    for y in range(height):
        row = y * width * 3
        for x in range(width):
            color = accent if y < 60 else background
            if 60 <= y < 74:
                color = ink
            i = row + x * 3
            pixels[i], pixels[i + 1], pixels[i + 2] = color
    label = str(number)
    scale = 34
    glyph_w = 5 * scale
    gap = scale
    total_w = len(label) * glyph_w + (len(label) - 1) * gap
    origin_x = (width - total_w) // 2
    origin_y = (height - 7 * scale) // 2
    for index, ch in enumerate(label):
        glyph = DIGIT_GLYPHS[ch]
        gx = origin_x + index * (glyph_w + gap)
        for gy, line in enumerate(glyph):
            for px, bit in enumerate(line):
                if bit != "1":
                    continue
                for dy in range(scale):
                    for dx in range(scale):
                        x = gx + px * scale + dx
                        y = origin_y + gy * scale + dy
                        if 0 <= x < width and 0 <= y < height:
                            i = (y * width + x) * 3
                            pixels[i], pixels[i + 1], pixels[i + 2] = ink
    return encode_png_rgb(width, height, bytes(pixels))


def make_bmp(width: int = 480, height: int = 240) -> bytes:
    row_size = (width * 3 + 3) & ~3
    pixels = bytearray()
    for y in range(height - 1, -1, -1):
        row = bytearray()
        for x in range(width):
            r = int(250 - 70 * x / width)
            g = int(150 + 70 * y / height)
            b = int(90 + 110 * x / width)
            row += bytes((b, g, r))
        row += b"\x00" * (row_size - width * 3)
        pixels += row
    header = bytearray()
    header += b"BM"
    header += (54 + len(pixels)).to_bytes(4, "little")
    header += (0).to_bytes(4, "little")
    header += (54).to_bytes(4, "little")
    header += (40).to_bytes(4, "little")
    header += width.to_bytes(4, "little") + height.to_bytes(4, "little")
    header += (1).to_bytes(2, "little") + (24).to_bytes(2, "little")
    header += (0).to_bytes(4, "little") + len(pixels).to_bytes(4, "little")
    header += (2835).to_bytes(4, "little") * 2 + (0).to_bytes(4, "little") * 2
    return bytes(header + pixels)


def make_animated_gif(width: int = 240, height: int = 180) -> bytes:
    """Three-frame animated GIF drawn on an 8-colour palette."""
    palette = [
        (250, 244, 232),
        (224, 102, 27),
        (36, 26, 16),
        (245, 196, 120),
        (120, 66, 48),
        (255, 255, 255),
        (88, 132, 120),
        (198, 120, 86),
    ]
    frames = []
    for index in range(3):
        pixels = bytearray(width * height)
        cx = 60 + index * 60
        for y in range(height):
            row = y * width
            for x in range(width):
                color = 0
                if 40 <= y < 56:
                    color = 1
                elif y > 140:
                    color = 4 if y > 160 else 7
                if (x - cx) ** 2 + (y - 90) ** 2 < 34 * 34:
                    color = 3 if index == 1 else 1
                if 24 <= x < 32 and 20 <= y < 36 + index * 8:
                    color = 2
                pixels[row + x] = color
        frames.append(bytes(pixels))

    def lzw_encode(indices: bytes, min_code_size: int = 3) -> bytes:
        clear = 1 << min_code_size
        end = clear + 1
        code_size = min_code_size + 1
        bits = 0
        bit_count = 0
        out = bytearray()

        def emit(code: int) -> None:
            nonlocal bits, bit_count
            bits |= code << bit_count
            bit_count += code_size
            while bit_count >= 8:
                out.append(bits & 0xFF)
                bits >>= 8
                bit_count -= 8

        emit(clear)
        for value in indices:
            emit(clear)
            emit(value)
        emit(end)
        if bit_count:
            out.append(bits & 0xFF)
        return bytes(out)

    out = bytearray(b"GIF89a")
    out += width.to_bytes(2, "little") + height.to_bytes(2, "little")
    out += bytes((0xF2, 0, 0))
    for r, g, b in palette:
        out += bytes((r, g, b))
    out += b"\x21\xFF\x0BNETSCAPE2.0\x03\x01\x00\x00\x00"
    for frame in frames:
        out += b"\x21\xF9\x04\x04" + (40).to_bytes(2, "little") + b"\x00\x00"
        out += b"\x2C" + (0).to_bytes(2, "little") * 2
        out += width.to_bytes(2, "little") + height.to_bytes(2, "little") + b"\x00"
        out += bytes((3,))
        data = lzw_encode(frame)
        position = 0
        while position < len(data):
            block = data[position:position + 255]
            out += bytes((len(block),)) + block
            position += len(block)
        out += b"\x00"
    out += b"\x3B"
    return bytes(out)


def _rar_header(body: bytes) -> bytes:
    return (zlib.crc32(body) & 0xFFFF).to_bytes(2, "little") + body


def make_rar_stored(entries: list[tuple[str, bytes]]) -> bytes:
    """Minimal RAR 4.x archive with stored (uncompressed) entries."""
    out = bytearray(b"Rar!\x1a\x07\x00")
    main = b"\x73" + (0).to_bytes(2, "little") + (13).to_bytes(2, "little")
    main += (0).to_bytes(2, "little") + (0).to_bytes(4, "little")
    out += _rar_header(main)
    for name, data in entries:
        name_bytes = name.encode("utf-8")
        body = bytearray()
        body += b"\x74"
        body += (0x8000).to_bytes(2, "little")
        body += (32 + len(name_bytes)).to_bytes(2, "little")
        body += len(data).to_bytes(4, "little") * 2
        body += b"\x02"
        body += (zlib.crc32(data) & 0xFFFFFFFF).to_bytes(4, "little")
        body += (0).to_bytes(4, "little")
        body += bytes((20, 0x30))
        body += len(name_bytes).to_bytes(2, "little")
        body += (0x20).to_bytes(4, "little")
        body += name_bytes
        out += _rar_header(bytes(body))
        out += data
    end = b"\x7b" + (0x4000).to_bytes(2, "little") + (7).to_bytes(2, "little")
    out += _rar_header(end)
    return bytes(out)


def make_inside_pdf() -> bytes:
    pdf = Pdf()
    page = pdf.new_page()
    page.rect(0, 0, pdf.w, pdf.h, (0.984, 0.953, 0.906))
    page.rect(48, 48, 80, 10, PUMPKIN)
    page.text(48, 110, "Inside the archive", size=28, font=2, color=INK)
    page.text(48, 180, "This PDF was opened straight from inside a ZIP archive.", size=13, font=3, color=INK)
    return pdf.build(title="Inside Doc", author="Pulp Samples", subject="Archive entry sample")


def make_form_intake() -> bytes:
    """Builds a one-page PDF with an AcroForm: two text fields and one checkbox."""
    objects: list[bytes] = []

    def add(body: bytes) -> int:
        objects.append(body)
        return len(objects)

    catalog = add(b"")
    pages = add(b"")
    page = add(b"")
    font = add(b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
    zapf = add(b"<< /Type /Font /Subtype /Type1 /BaseFont /ZapfDingbats >>")
    ops = [
        "q 0.98 0.953 0.906 rg 0 0 595 842 re f Q",
        "BT /F1 24 Tf 0.141 0.102 0.063 rg 70 742 Td (Pulp Form Intake) Tj ET",
        "BT /F1 12 Tf 0.478 0.416 0.345 rg 70 706 Td (Full Name) Tj ET",
        "BT /F1 12 Tf 0.478 0.416 0.345 rg 70 646 Td (Email) Tj ET",
        "BT /F1 12 Tf 0.478 0.416 0.345 rg 118 528 Td (I agree to keep Pulp offline) Tj ET",
    ]
    raw = "\n".join(ops).encode("latin-1")
    comp = zlib.compress(raw, 9)
    content = add(b"<< /Length " + str(len(comp)).encode() + b" /Filter /FlateDecode >>\nstream\n" + comp + b"\nendstream")
    full_name = add(
        b"<< /Type /Annot /Subtype /Widget /FT /Tx /T (full_name) /TU (Full Name) /V () /DV () "
        b"/Rect [70 660 420 692] /F 4 /P " + str(page).encode() + b" 0 R /DA (/Helv 12 Tf 0 g) /Border [0 0 1] >>"
    )
    email = add(
        b"<< /Type /Annot /Subtype /Widget /FT /Tx /T (email) /TU (Email) /V () /DV () "
        b"/Rect [70 600 420 632] /F 4 /P " + str(page).encode() + b" 0 R /DA (/Helv 12 Tf 0 g) /Border [0 0 1] >>"
    )
    agree = add(b"")
    ap_yes = add(b"")
    ap_off = add(b"")
    acro = add(
        b"<< /Fields [" + f"{full_name} 0 R {email} 0 R {agree} 0 R".encode() + b"] "
        b"/DR << /Font << /Helv " + str(font).encode() + b" 0 R /ZaDb " + str(zapf).encode() + b" 0 R >> >> "
        b"/DA (/Helv 12 Tf 0 g) /NeedAppearances true >>"
    )
    objects[catalog - 1] = f"<< /Type /Catalog /Pages {pages} 0 R /AcroForm {acro} 0 R >>".encode()
    objects[pages - 1] = f"<< /Type /Pages /Kids [{page} 0 R] /Count 1 >>".encode()
    objects[page - 1] = (
        f"<< /Type /Page /Parent {pages} 0 R /MediaBox [0 0 595 842] "
        f"/Resources << /Font << /F1 {font} 0 R >> >> /Contents {content} 0 R "
        f"/Annots [{full_name} 0 R {email} 0 R {agree} 0 R] >>"
    ).encode()
    yes_ops = b"q 0 0 0 RG 2 w 4 11 m 9 5 l 18 17 l S Q"
    objects[ap_yes - 1] = (
        b"<< /Type /XObject /Subtype /Form /BBox [0 0 22 22] /Resources << >> /Length "
        + str(len(yes_ops)).encode()
        + b" >>\nstream\n"
        + yes_ops
        + b"\nendstream"
    )
    objects[ap_off - 1] = b"<< /Type /XObject /Subtype /Form /BBox [0 0 22 22] /Resources << >> /Length 0 >>\nstream\nendstream"
    objects[agree - 1] = (
        b"<< /Type /Annot /Subtype /Widget /FT /Btn /T (agree) /TU (Agree) /V /Off /AS /Off "
        b"/Rect [88 520 110 542] /F 4 /P " + str(page).encode() + b" 0 R /DA (/ZaDb 0 Tf 0 g) "
        b"/AP << /N << /Yes " + str(ap_yes).encode() + b" 0 R /Off " + str(ap_off).encode() + b" 0 R >> >> "
        b"/MK << /CA (4) >> >>"
    )
    out = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for i, body in enumerate(objects, start=1):
        offsets.append(len(out))
        out += f"{i} 0 obj\n".encode() + body + b"\nendobj\n"
    xref_at = len(out)
    out += f"xref\n0 {len(objects) + 1}\n".encode()
    out += b"0000000000 65535 f \n"
    for off in offsets[1:]:
        out += f"{off:010d} 00000 n \n".encode()
    out += (
        f"trailer\n<< /Size {len(objects) + 1} /Root {catalog} 0 R >>\n"
        f"startxref\n{xref_at}\n%%EOF\n"
    ).encode()
    return bytes(out)


def make_media_samples() -> dict[str, bytes]:
    import gzip
    import io
    import tarfile
    import zipfile

    def zip_bytes(entries: list[tuple[str, bytes]]) -> bytes:
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
            for name, data in entries:
                info = zipfile.ZipInfo(name, date_time=(2027, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                archive.writestr(info, data)
        return buffer.getvalue()

    comic_pages = [make_page_png(number) for number in (1, 2, 10)]
    cbz = zip_bytes([("1.png", comic_pages[0]), ("2.png", comic_pages[1]), ("10.png", comic_pages[2])])
    cbr = make_rar_stored([("1.png", make_page_png(1)), ("2.png", make_page_png(2))])

    notes_md = "# Pack notes\n\n- One archive\n- Many readers\n"
    inner_txt = "Inner text file inside the archive.\n"
    pack_zip = zip_bytes(
        [
            ("notes.md", notes_md.encode("utf-8")),
            ("folder/inner.txt", inner_txt.encode("utf-8")),
            ("docs/Inside Doc.pdf", make_inside_pdf()),
        ]
    )

    tar_buffer = io.BytesIO()
    with gzip.GzipFile(fileobj=tar_buffer, mode="wb", mtime=0) as gz:
        with tarfile.open(fileobj=gz, mode="w") as archive:
            for name, payload in (
                ("readme.txt", b"Archive Notes\n"),
                ("notes/inside.md", b"# Inside the tar\n\nA markdown file in a tar.gz archive.\n"),
            ):
                info = tarfile.TarInfo(name)
                info.size = len(payload)
                info.mtime = 0
                info.mode = 0o644
                archive.addfile(info, io.BytesIO(payload))
    targz = tar_buffer.getvalue()

    return {
        "Image Photo.png": make_photo_png(),
        "Image Animation.gif": make_animated_gif(),
        "Image Banner.bmp": make_bmp(),
        "Comic Mini.cbz": cbz,
        "Comic Rar.cbr": cbr,
        "Archive Pack.zip": pack_zip,
        "Archive Notes.tar.gz": targz,
    }


def make_tone_wav(seconds: float = 8.0, rate: int = 16000) -> bytes:
    import io
    import math
    import struct
    import wave

    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(rate)
        frames = bytearray()
        total = int(seconds * rate)
        fade = int(0.08 * rate)
        for i in range(total):
            envelope = 1.0
            if i < fade:
                envelope = i / fade
            elif i > total - fade:
                envelope = (total - i) / fade
            sample = math.sin(2 * math.pi * 440.0 * i / rate) * 0.28 * envelope
            frames.extend(struct.pack("<h", int(sample * 32767)))
        wav.writeframes(bytes(frames))
    return buffer.getvalue()


def make_text_media_samples() -> dict[str, bytes]:
    srt = (
        "1\n"
        "00:00:00,000 --> 00:00:02,500\n"
        "A steady tone plays from the library.\n\n"
        "2\n"
        "00:00:02,500 --> 00:00:05,000\n"
        "زیرنویس فارسی همراه رسانه\n\n"
        "3\n"
        "00:00:05,000 --> 00:00:08,000\n"
        "Sidecar subtitles load straight from the library.\n"
    )
    vtt = (
        "WEBVTT\n\n"
        "00:00.000 --> 00:02.500\n"
        "First cue from a WebVTT file\n\n"
        "00:02.500 --> 00:05.000\n"
        "Second cue keeps <b>markup</b> stripped\n\n"
        "00:05.000 --> 00:08.000\n"
        "نکتهٔ سوم به فارسی\n"
    )
    json_sample = (
        "{\n"
        '  "library": {\n'
        '    "name": "Pulp",\n'
        '    "offline": true,\n'
        '    "formats": ["pdf", "epub", "cbz", "srt"],\n'
        '    "version": 2\n'
        "  },\n"
        '  "reading": {\n'
        '    "theme": "paper",\n'
        '    "fontScale": 1.0,\n'
        '    "rtl": true,\n'
        '    "lastBookmark": null\n'
        "  }\n"
        "}\n"
    )
    kotlin_sample = (
        "// Pulp code viewer sample\n"
        "package demo\n\n"
        "data class Book(val title: String, val pages: Int = 1)\n\n"
        "fun openBook(name: String): Book {\n"
        "    val pages = 128\n"
        '    return Book(title = name, pages = pages)\n'
        "}\n\n"
        "/* Highlighting happens in Rust */\n"
        'val label = "Offline first"\n'
    )
    return {
        "Media Tone.wav": make_tone_wav(),
        "Sidecar Media Tone.srt": srt.encode("utf-8"),
        "Subtitle Demo.vtt": vtt.encode("utf-8"),
        "Code Sample.json": json_sample.encode("utf-8"),
        "Code Demo.kt": kotlin_sample.encode("utf-8"),
    }


def main() -> int:
    DEBUG_SAMPLES.mkdir(parents=True, exist_ok=True)
    TESTING_SAMPLES.mkdir(parents=True, exist_ok=True)
    samples = {
        "The Art of Reading.pdf": make_art_of_reading(),
        "Pulp Design Systems.pdf": make_design_systems(),
        "Algorithms Notes.pdf": make_algorithms(),
        "Persian Typography.pdf": make_persian_typography(),
    }
    reflow = make_reflow_samples()
    samples.update(reflow)
    office = make_office_samples()
    samples.update(office)
    media = make_media_samples()
    samples.update(media)
    text_media = make_text_media_samples()
    samples.update(text_media)
    samples["Form Intake.pdf"] = make_form_intake()
    debug_only = set(reflow) | set(office) | set(media) | set(text_media) | {"Form Intake.pdf"}
    for name, data in samples.items():
        folders = (DEBUG_SAMPLES,) if name in debug_only else (DEBUG_SAMPLES, TESTING_SAMPLES)
        for folder in folders:
            (folder / name).write_bytes(data)
        print(f"wrote {name}: {len(data)} bytes")
    legacy = make_legacy_book()
    (TESTING_SAMPLES / "legacy-book.pdf").write_bytes(legacy)
    write_png_gradient(TESTING_SAMPLES / "legacy-cover.png")
    print(f"wrote legacy-book.pdf: {len(legacy)} bytes + legacy-cover.png")
    return 0


if __name__ == "__main__":
    sys.exit(main())
