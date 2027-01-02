# شواهد مرحلهٔ ۰۶ — تصویر، کمیک و آرشیو

- **HEAD شواهد:** `3585272` (روی `update-v2`) — شامل `archive.rs` در Rust (ZIP/CBZ، 7z/CB7، RAR/CBR، TAR/CBT، TAR.GZ و GZIP با سقف‌های امنیتی)، `ImageScreen`/`ImageViewModel`، `ComicScreen`/`ComicViewModel`، `ArchiveScreen`/`ArchiveViewModel`، پشتیبانی sniff و ورود کتابخانه.
- **CI:** [اجرای 53226642559](https://github.com/khiyarusa/pulp-pdf/actions/runs/53226642559) — Rust، Android و Emulator evidence هر سه سبز.

## چه چیزی در این مرحله پیاده شد

- **Rust (`archive.rs`):** فهرست‌گیری و استخراج امن از ZIP/CBZ (`zip`)، 7z/CB7 (`sevenz-rust`)، RAR/CBR (`rar-reader`)، TAR/CBT (`tar`)، TAR.GZ/GZIP (`flate2`)؛ سقف ۲۰٬۰۰۰ ورودی، ۲۵۶MiB برای هر ورودی، ۱GiB مجموع، رد بمب فشرده‌سازی (نسبت >۵۰۰ برای مجموع >۶۴MiB)، رد مسیرهای خطرناک (`..`، مسیر مطلق، حرف درایو، NUL) با خطای `ArchiveUnsafe`، رمزدارها با `ArchiveEncrypted`؛ هیچ نوشتنی روی فایل‌سیستم انجام نمی‌شود؛ ۱۰ تست واحد + ۴ تست روی نمونه‌های واقعی مخزن (`tests/archive_samples.rs`).
- **Sniff:** تصاویر `jpg/png/webp/gif/bmp/heic/avif` و آرشیو/کمیک‌های `zip/cbz/cb7/cbr/rar/7z/tar/cbt/tgz/targz/gzip` اکنون `available_now=true`؛ TIFF/SVG و آرشیوهای فشردهٔ دیگر هنوز پیام روشن «به‌روزرسانی بعدی» می‌دهند.
- **Kotlin — تصویر:** `ImageScreen` با زوم دو انگشتی/دابل‌تپ و دکمه‌های زوم (بازاستفاده از `ZoomMath`)، پن/بازنشانی، نمایش GIF/WebP متحرک با `AnimatedImageDrawable` روی ساعت فریم Compose، رمزگشایی نمونه‌برداری‌شده در نخ پس‌زمینه، جلد کتابخانه از خود تصویر.
- **Kotlin — کمیک:** `ComicScreen` با `HorizontalPager`، ترتیب طبیعی صفحه‌ها (`compareNatural` + تست واحد)، استخراج و رمزگشایی صفحه‌ها در پس‌زمینه با کش LRU و گرم‌کردن صفحه‌های مجاور، حالت راست‌به‌چپ مانگا (ذخیره در `SettingsStore`)، ادامه از آخرین صفحه، جلد از اولین صفحه.
- **Kotlin — آرشیو:** `ArchiveScreen` با پیمایش پوشه‌ها، اندازهٔ ورودی‌ها، قفل ورودی‌های رمزدار، و باز کردن سند داخل آرشیو با یک لمس (استخراج در Rust → ورود به کتابخانه → باز شدن در خوانندهٔ مناسب همان نوع).
- **شواهد:** نمونه‌های `Image Photo.png`، `Image Animation.gif` (۳ فریم)، `Image Banner.bmp`، `Comic Mini.cbz` (صفحه‌های 1/2/10)، `Comic Rar.cbr`، `Archive Pack.zip` (سند PDF و Markdown داخل)، `Archive Notes.tar.gz`؛ فاز `stage6_media_phase` در `capture.py`.

## زمان باز شدن نمونه‌ها (`PulpMedia`)

| فرمت | انیمیشن | عرض | ارتفاع | زمان (ms) |
|---|---|---|---|---|
| png | false | 900 | 1200 | 145 |
| gif | true | 240 | 180 | 84 |
| bmp | false | 480 | 240 | 205 |

| فرمت | صفحه | زمان (ms) |
|---|---|---|
| cbz | 3 | 98 |
| cbr | 2 | 183 |

| فرمت | ورودی | زمان (ms) |
|---|---|---|
| zip | 3 | 63 |
| zip | 3 | 75 |
| tar | 2 | 114 |

## فایل‌های این پوشه

- `image_viewer_fa.png`، `image_zoomed_fa.png` — نمایشگر تصویر و زوم.
- `image_animated_fa.png` — GIF متحرک در حال پخش.
- `image_bmp_fa.png` — تصویر BMP.
- `library_media_fa.png`، `library_comic_fa.png` — کتابخانه با نشان‌های تصویر/کمیک/آرشیو.
- `comic_fa.png`، `comic_page2_fa.png`، `comic_rtl_fa.png`، `comic_cbr_fa.png` — خوانندهٔ کمیک (CBZ و CBR) و حالت راست‌به‌چپ.
- `archive_zip_fa.png`، `archive_folder_fa.png`، `archive_inner_pdf_fa.png`، `archive_inner_md_fa.png`، `archive_tar_fa.png` — مرورگر آرشیو، پوشه‌ها و باز کردن سند داخل آرشیو.
- `media_timing.txt`، `logcat_media.txt`، `metrics.json`، `a11y.json`، `a11y_library.xml` — خروجی خام.

## باقی‌ماندهٔ این مرحله

- TIFF و SVG (رمزگشا در Rust)، پیش‌نمایش تصویر داخل آرشیو بدون ورود به کتابخانه، و صفحه‌بندی/زوم کمیک.
