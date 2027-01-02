# شواهد مرحلهٔ ۰۴ — فرمت‌های جریانی (ری‌فلو)

- **HEAD شواهد:** `3585272` (روی `update-v2`) — شامل هستهٔ Rust `reflow.rs` (EPUB/FB2/MOBI/HTML/RTF/Markdown/متن)، `ReflowScreen`/`ReflowViewModel`، خوانش جهت‌محور متن (LTR در رابط فارسی و RTL در متن فارسی)، و اصلاح‌های جدول/اسلاید/سرصفحهٔ شیت.
- **CI:** [اجرای 53226642559](https://github.com/khiyarusa/pulp-pdf/actions/runs/53226642559) — Rust، Android (تست، lint، APK دیباگ و ریلیز) و Emulator evidence هر سه سبز.
- **محیط:** همان امولاتور API 34 `google_apis` `x86_64` با GPU نرم‌افزاری swiftshader؛ APK دیباگ برای اسکرین‌شات‌های فارسی/انگلیسی.

## چه چیزی در این مرحله پیاده شد

- **هستهٔ Rust (`reflow.rs`):** استخراج EPUB (ZIP + `container.xml` + OPF + spine + تصاویر)، FB2 (بخش‌ها، عنوان، نویسنده، تصویر)، MOBI (PalmDOC + PalmDB + هدر MOBI)، HTML (تگ‌ها، entityها، عنوان/نویسنده، تصاویر محلی)، RTF (گروه‌ها، جدول فونت، `\'hh` با cp1252، `\uN` با skip)، Markdown (سرفصل، لیست، نقل‌قول، کد، قاعده) و متن ساده؛ سقف‌های امنیتی اندازه/بلوک/تصویر و خطاهای `ReflowCorrupt`/`ReflowUnsupported`/`ReflowTooLarge`؛ ۹ تست واحد + ۳ تست روی نمونه‌های واقعی مخزن.
- **Sniff:** EPUB/FB2/MOBI/HTML/Markdown/RTF/متن ساده `available_now=true` با تست ماتریس و proptest.
- **Kotlin:** `PulpCore.extractReflow`، `ReflowFormats` (MIME/فرمت/پسوند/جلد) با تست واحد، ورود فایل‌های غیر PDF از `PulpStore` (عنوان/نویسنده از هسته، شمارش فصل، جلد از اولین تصویر، MIME واقعی)، خوانندهٔ ری‌فلو `ReflowScreen`/`ReflowViewModel` (فهرست فصل‌ها، نشانک، ادامه از همان فصل، سه قلم، اندازهٔ ۸۰–۱۸۰٪، چهار تم، تصاویر با رمزگشایی خارج از نخ اصلی)، مسیریابی خودکار در `PulpApp`، نشان فرمت و «فصل» در کتابخانه، ذخیرهٔ قلم/اندازه در `SettingsStore`.
- **جهت متن (اصلاح این اجرا):** جهت پایهٔ هر بلوک از اولین حرف قوی آن تعیین می‌شود (`core/ui/text/Bidi.kt`) تا متن انگلیسی در رابط فارسی نقطه‌گذاری و تراز درست داشته باشد؛ جدول‌های DOCX/ODT برای محتوای لاتین تمام‌عرض و چپ‌به‌راست می‌شوند؛ نقل‌قول و فهرست هم جهت می‌گیرند؛ سایه‌های محو بالا/پایین خواننده برای خوانایی نوارها.
- **شواهد:** نمونه‌های `Reflow Book.epub`، `Reflow Fiction.fb2`، `Reflow Guide.html`، `Reflow Notes.md`، `Reflow Letter.rtf`، `Reflow Plain.txt` در `make_samples.py` و فاز `stage4_reflow_phase` در `capture.py`.

## زمان باز شدن نمونه‌ها (`PulpReflow`، نخ پس‌زمینه)

| فرمت | فصل | بلوک | تصویر | زمان باز شدن (ms) |
|---|---|---|---|---|
| epub | 2 | 13 | 1 | 149 |
| fb2 | 2 | 8 | 0 | 75 |
| markdown | 1 | 10 | 0 | 192 |
| rtf | 1 | 3 | 0 | 105 |
| txt | 1 | 4 | 0 | 155 |

## فایل‌های این پوشه

- `stage4_reflow.gif` — ویدیوی فشردهٔ EPUB: اسکرول، تصویر، فهرست، فصل فارسی، پنل قلم/تم، تم شب.
- `reflow_epub_fa.png`، `reflow_epub_image_fa.png`، `reflow_toc_fa.png`، `reflow_chapter_persian_fa.png`، `reflow_type_panel_fa.png`، `reflow_night_font_fa.png`، `reflow_night_reading_fa.png`، `reflow_bookmarked_fa.png` — EPUB در رابط فارسی.
- `reflow_fb2_fa.png`، `reflow_markdown_fa.png`، `reflow_rtf_fa.png`، `reflow_plain_fa.png` — بقیهٔ فرمت‌ها.
- `reflow_en.png` — خوانندهٔ ری‌فلو در رابط انگلیسی.
- `library_reflow_fa.png` — کتابخانه با نشان فرمت و شمار فصل.
- `reflow_timing.txt`، `logcat_reflow.txt`، `metrics.json` — خروجی خام.

## باقی‌ماندهٔ این مرحله

- لنگر حاشیه‌نویسی روی متن ری‌فلو (اکنون حاشیه‌نویسی روی PDF است).
- تصاویر `<binary>` در FB2 و آرشیو FB2.ZIP.
