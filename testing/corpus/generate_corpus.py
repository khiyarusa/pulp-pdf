#!/usr/bin/env python3
"""Generate Pulp's synthetic, license-clean PDF test corpus using only the Python stdlib.

Outputs are deterministic and contain no third-party content. Keep this script dependency-free
so CI can regenerate fixtures. Advanced fixtures (AcroForms, encryption, digital signatures,
Persian/Arabic/CJK embedded fonts) are intended to be generated with the optional Apache PDFBox
script once a device/emulator test runner consumes them; see TEST_PLAN.md.
"""
from __future__ import annotations

import os
import struct
import zlib
from pathlib import Path

OUT = Path(__file__).resolve().parent / "generated"


def pdf_escape(text: str) -> str:
    return text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")


class PdfBuilder:
    def __init__(self) -> None:
        self.objects: list[bytes] = []

    def reserve(self) -> int:
        self.objects.append(b"")
        return len(self.objects)

    def set(self, number: int, body: bytes) -> None:
        self.objects[number - 1] = body

    def add(self, body: bytes) -> int:
        self.objects.append(body)
        return len(self.objects)

    def add_stream(self, dictionary: str, data: bytes) -> int:
        body = f"<< {dictionary} /Length {len(data)} >>\nstream\n".encode("latin-1") + data + b"\nendstream"
        return self.add(body)

    def build(self, root: int) -> bytes:
        out = bytearray(b"%PDF-1.7\n%\xe2\xe3\xcf\xd3\n")
        offsets = [0]
        for i, body in enumerate(self.objects, start=1):
            offsets.append(len(out))
            out.extend(f"{i} 0 obj\n".encode("latin-1"))
            out.extend(body)
            out.extend(b"\nendobj\n")
        xref = len(out)
        out.extend(f"xref\n0 {len(self.objects) + 1}\n".encode("latin-1"))
        out.extend(b"0000000000 65535 f \n")
        for off in offsets[1:]:
            out.extend(f"{off:010d} 00000 n \n".encode("latin-1"))
        out.extend(f"trailer\n<< /Size {len(self.objects) + 1} /Root {root} 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode("latin-1"))
        return bytes(out)


def text_pdf(title: str, pages: list[list[str]], *, sizes=((595, 842),), rotations=None, links=None, outline=False) -> bytes:
    b = PdfBuilder()
    catalog = b.reserve()
    pages_obj = b.reserve()
    font = b.add(b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    page_nums = []
    outline_items = []
    for idx, lines in enumerate(pages):
        content_ops = ["BT", "/F1 18 Tf", "72 760 Td"]
        for li, line in enumerate(lines):
            if li > 0:
                content_ops.append("0 -26 Td")
            content_ops.append(f"({pdf_escape(line)}) Tj")
        content_ops.append("ET")
        content = "\n".join(content_ops).encode("latin-1")
        content_obj = b.add_stream("", content)
        page = b.reserve()
        w, h = sizes[idx % len(sizes)]
        rot = 0 if rotations is None else rotations[idx % len(rotations)]
        annots = []
        if links:
            for link in links.get(idx, []):
                rect = link["rect"]
                if "uri" in link:
                    action = f"<< /S /URI /URI ({pdf_escape(link['uri'])}) >>"
                else:
                    action = f"<< /S /GoTo /D [ {page} 0 R /XYZ 0 842 0 ] >>"
                annot = b.add(
                    f"<< /Type /Annot /Subtype /Link /Rect [ {rect[0]} {rect[1]} {rect[2]} {rect[3]} ] "
                    f"/Border [0 0 1] /A {action} >>".encode("latin-1")
                )
                annots.append(annot)
        annot_part = (" /Annots [ " + " ".join(f"{a} 0 R" for a in annots) + " ]") if annots else ""
        b.set(
            page,
            f"<< /Type /Page /Parent {pages_obj} 0 R /MediaBox [0 0 {w} {h}] /Rotate {rot} "
            f"/Resources << /Font << /F1 {font} 0 R >> >> /Contents {content_obj} 0 R{annot_part} >>".encode("latin-1"),
        )
        page_nums.append(page)
        if outline:
            title_obj = b.add(f"<< /Title ({pdf_escape(f'{title} - Section {idx + 1}')}) /Parent 0 0 R /Dest [ {page} 0 R /Fit ] >>".encode("latin-1"))
            outline_items.append(title_obj)
    b.set(pages_obj, f"<< /Type /Pages /Kids [ {' '.join(f'{p} 0 R' for p in page_nums)} ] /Count {len(page_nums)} >>".encode("latin-1"))
    catalog_extra = ""
    if outline and outline_items:
        outlines = b.reserve()
        for item in outline_items:
            # Patch Parent reference to the outlines root.
            b.objects[item - 1] = b.objects[item - 1].replace(b"/Parent 0 0 R", f"/Parent {outlines} 0 R".encode("latin-1"))
        for i, item in enumerate(outline_items):
            extra = ""
            if i > 0:
                extra += f" /Prev {outline_items[i - 1]} 0 R"
            if i + 1 < len(outline_items):
                extra += f" /Next {outline_items[i + 1]} 0 R"
            b.objects[item - 1] = b.objects[item - 1][:-3] + extra.encode("latin-1") + b" >>"
        b.set(outlines, f"<< /Type /Outlines /First {outline_items[0]} 0 R /Last {outline_items[-1]} 0 R /Count {len(outline_items)} >>".encode("latin-1"))
        catalog_extra = f" /Outlines {outlines} 0 R /PageMode /UseOutlines"
    b.set(catalog, f"<< /Type /Catalog /Pages {pages_obj} 0 R{catalog_extra} >>".encode("latin-1"))
    info = b.add(f"<< /Title ({pdf_escape(title)}) /Author (Pumpkin Labs synthetic corpus) /Producer (Pulp test corpus generator) >>".encode("latin-1"))
    data = bytearray(b.build(catalog))
    # Attach Info to the trailer (simple splice before startxref).
    marker = b"trailer\n<< "
    pos = data.rfind(marker)
    if pos >= 0:
        data[pos + len(marker):pos + len(marker)] = f"/Info {info} 0 R ".encode("latin-1") + data[pos + len(marker):]
    return bytes(data)


def image_only_pdf(width: int, height: int, rgb: tuple[int, int, int], extra_page: bool = False) -> bytes:
    b = PdfBuilder()
    catalog = b.add(b"")
    pages_obj = b.add(b"")
    pixel = bytes(rgb) * width
    raw = pixel * height
    image = b.add_stream(
        f"/Type /XObject /Subtype /Image /Width {width} /Height {height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode",
        zlib.compress(raw, 9),
    )
    content = b.add_stream("", b"q 595 0 0 842 0 0 cm /Im0 Do Q")
    pages = []
    for _ in range(2 if extra_page else 1):
        page = b.add(
            f"<< /Type /Page /Parent {pages_obj} 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /Im0 {image} 0 R >> >> /Contents {content} 0 R >>".encode("latin-1")
        )
        pages.append(page)
    b.set(pages_obj, f"<< /Type /Pages /Kids [ {' '.join(f'{p} 0 R' for p in pages)} ] /Count {len(pages)} >>".encode("latin-1"))
    b.set(catalog, f"<< /Type /Catalog /Pages {pages_obj} 0 R >>".encode("latin-1"))
    return b.build(catalog)


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    files: dict[str, bytes] = {}
    files["text-simple.pdf"] = text_pdf("Synthetic simple text", [["Pulp synthetic test document", "The quick brown fox jumps over the lazy dog.", "Searchable keyword: pumpkin lattices."]])
    files["text-multipage.pdf"] = text_pdf(
        "Synthetic multipage with outline links",
        [[f"Synthetic page {i + 1}", f"Alpha beta gamma page-{i + 1}. Search term: lantern.", "Pulp keeps an offline annotation studio."] for i in range(6)],
        links={
            0: [
                {"rect": [70, 700, 400, 730], "uri": "https://example.invalid/pulp-synthetic-link"},
                {"rect": [70, 650, 400, 680], "page": 2},
            ]
        },
        outline=True,
    )
    files["rotated-mixed.pdf"] = text_pdf(
        "Synthetic rotated and mixed sizes",
        [["Portrait page"], ["Rotated 90 degrees clockwise"], ["Landscape page"], ["Upside-down page"]],
        sizes=((595, 842), (595, 842), (842, 595), (420, 595)),
        rotations=(0, 90, 0, 180),
    )
    files["plain-image-only.pdf"] = image_only_pdf(96, 128, (217, 107, 31), extra_page=True)
    files["large-300-pages.pdf"] = text_pdf(
        "Synthetic 300 page document",
        [[f"Large synthetic page {i + 1}", "This fixture checks paging, thumbnails and on-demand rendering without loading every page."] for i in range(300)],
    )
    files["unusual-large-page.pdf"] = text_pdf(
        "Synthetic oversized page",
        [["Oversized page 2000 x 3000 pt", "Used to test adaptive pixel budgets and zoom anchoring."]],
        sizes=((2000, 3000),),
    )
    files["truncated.pdf"] = files["text-simple.pdf"][:120]
    files["malformed.pdf"] = b"%PDF-1.7\nthis is not a valid PDF body\n1 0 obj\n<< /Type /Catalog >>\n"
    files["empty.pdf"] = b""
    for name, data in files.items():
        (OUT / name).write_bytes(data)
    print(f"Generated {len(files)} synthetic fixtures in {OUT}")
    for name in sorted(files):
        print(f"  {name}: {len(files[name])} bytes")


if __name__ == "__main__":
    main()
