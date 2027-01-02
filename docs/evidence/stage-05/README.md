# شواهد مرحلهٔ ۰۵ — سندهای اداری (DOCX/ODT، XLSX/ODS/CSV/TSV، PPTX/ODP)

- **HEAD شواهد:** `3585272` (روی `update-v2`) — شامل `office.rs` در Rust (DOCX/ODT به ری‌فلو با جدول و تصویر، XLSX/ODS/CSV/TSV به شیت، PPTX/ODP به اسلاید)، `SheetScreen`/`SheetViewModel`، `SlidesScreen`/`SlidesViewModel`، جدول تمام‌عرض در `ReflowScreen` و اصلاح جهت‌ها.
- **CI:** [اجرای 53226642559](https://github.com/khiyarusa/pulp-pdf/actions/runs/53226642559) — Rust، Android و Emulator evidence هر سه سبز.

## چه چیزی در این مرحله پیاده شد

- **Rust (`office.rs`):** DOCX و ODT به `ReflowDocument` با سرفصل/پاراگراف/فهرست/نقل‌قول/جدول (TSV در `ReflowBlockKind::Table`) و تصویر؛ XLSX/ODS/CSV/TSV به `SheetDocument` (چند شیت، سلول‌ها به‌صورت متن)؛ PPTX/ODP به `SlideDeck` (عنوان + بلوک‌ها)؛ ۸ تست واحد + ۴ تست روی نمونه‌های واقعی مخزن؛ سقف‌های امنیتی و خطاهای `ReflowCorrupt/Unsupported/TooLarge`؛ `extract_reflow` برای DOCX/ODT به مسیر اداری هدایت می‌شود.
- **Kotlin:** `DocumentKind { PDF, REFLOW, SHEET, SLIDES, IMAGE, COMIC, ARCHIVE }`، `PulpCore.extractOffice/extractSheet/extractSlides`، `PulpStore` بر اساس نوع سند، جدول `ReflowTableView` (تمام‌عرض برای ≤۴ ستون، اسکرول افقی برای بیشتر)، `SheetScreen` (تب شیت‌ها، سرصفحهٔ ثابت، اسکرول افقی مشترک، شمارهٔ ردیف، `sheet_root/sheet_back/sheet_tab_N/sheet_table/sheet_scroll/sheet_row_N`)، `SlidesScreen` (HorizontalPager، `slides_root/slides_back/slides_pager/slides_prev/slides_next/slide_card_N/slides_progress`)، `OfficeChrome.kt` (`OfficeBar`/`OfficeIconButton`)، مسیریابی در `PulpApp`، رشته‌های fa/en و نشان فرمت‌ها در کتابخانه.
- **جهت و صفحه‌آرایی:** جدول‌های محتوای لاتین چپ‌به‌راست و تمام‌عرض؛ عنوان و متن اسلایدها جهت‌محور و تمام‌عرض؛ زیرعنوان شیت با جداساز دوجهته (`U+2068/2069`) تا «Budget · ۲ شیت» درست خوانده شود.
- **شواهد:** نمونه‌های `Office Report.docx`، `Office Notes.odt`، `Office Budget.xlsx` (۴۵ ردیف، ۲ شیت)، `Office Stats.ods`، `Office Deck.pptx` (۳ اسلاید)، `Office Slides.odp`، `Office Data.csv`، `Office Tsv.tsv`؛ فاز `stage5_office_phase` در `capture.py`؛ تست‌های `tests/office_samples.rs`.

## زمان باز شدن نمونه‌ها (`PulpOffice`، نخ پس‌زمینه)

| فرمت | شیت | ردیف | زمان (ms) |
|---|---|---|---|
| xlsx | 2 | 45 | 89 |
| ods | 1 | 13 | 145 |
| csv | 1 | 6 | 45 |
| tsv | 1 | 4 | 91 |

| فرمت | اسلاید | زمان (ms) |
|---|---|---|
| pptx | 3 | 182 |
| odp | 2 | 5 |

## فایل‌های این پوشه

- `office_docx_fa.png`، `office_docx_table_fa.png` — DOCX در ری‌فلو با جدول واقعی.
- `office_odt_fa.png` — ODT با جدول و تصویر و متن فارسی.
- `office_xlsx_fa.png`، `office_xlsx_scrolled_fa.png`، `office_xlsx_sheet2_fa.png` — شیت با سرصفحهٔ ثابت، اسکرول و تب شیت دوم.
- `office_ods_fa.png`، `office_csv_fa.png`، `office_tsv_fa.png` — شیت‌های دیگر.
- `office_pptx_fa.png`، `office_pptx_slide2_fa.png`، `office_odp_fa.png` — نمایشگر اسلاید.
- `library_office_fa.png` — کتابخانه با نشان‌های DOCX/ODT/XLSX/ODS/CSV/TSV/PPTX/ODP.
- `office_timing.txt`، `logcat_office.txt`، `metrics.json` — خروجی خام.

## باقی‌ماندهٔ این مرحله

- تصاویر داخل اسلایدها و وفاداری کامل سبک‌های DOCX/ODT (رنگ/قلم).
- خروجی CSV از شیت و تبدیل DOCX/EPUB به PDF (مرحلهٔ ۱۰).
