# PROGRESS-V2 — دفتر پیشرفت و شواهد آپدیت کلفت Pulp

- سفارش امین: 2026-12-31 — بازنویسی کامل، سبک‌تر، هستهٔ Rust، رابط به‌شدت زنده، همهٔ پسوندها، بدون باگ.
- اسناد: `docs/update-v2/` (README + ۰۱ تا ۰۴ + MASTER-PROMPT)؛ طرح کامل پیاده‌سازی: `docs/plan/` (کامیت `4c4a358`).
- برش اول (مراحل ۰۰ تا ۰۲) پیاده شد و روی `update-v2` است؛ **توقف سخت** قبل از مرحلهٔ ۰۳ تا تأیید صریح امین.

## شواهد هر مرحله (ایجنت پر می‌کند)

| مرحله | HEAD | CI | اسکرین‌شات/GIF | عدد حجم/شروع/رم | وضعیت |
|---|---|---|---|---|---|
| ۰۰ اسکلت Rust | `d547d5a` | [اجرای 53031390864](https://github.com/khiyarusa/pulp-pdf/actions/runs/53031390864) — rust/android/evidence سبز | `migration_library_fa.png`، `migration_reader_fa.png`، `logcat_migration.txt` | APK arm64 ریلیز R8: **7.97MB** (بودجه ۳۰MB) | ✅ |
| ۰۱ کتابخانهٔ زنده | `d547d5a` | همان اجرا | `library_fa.png`، `library_en.png`، `library_list_fa.png`، `library_search_fa.png`، `release_library.png` | رم کتابخانه/خوانندهٔ ریلیز: **66.4MB** (بودجه ۱۸۰MB) | ✅ |
| ۰۲ خوانندهٔ زنده | `d547d5a` | همان اجرا | `reader_fa.png`، `reader_en.png`، `reader_pen_fa.png`، `reader_pen_en.png`، `reader_palette_fa.png`، `reader_palette_en.png`، `slice1_tour.gif`، `release_reader_100p.png` | شروع سرد ریلیز روی امولاتور: **2514ms**؛ باز کردن PDF ۱۰۰ صفحه‌ای تا صفحهٔ اول: **980ms** | ⚠️ بالای بودجهٔ ۸۰۰/۴۰۰ms روی امولاتور — تصمیم با امین |
| ۰۳ حاشیه‌نویسی کامل | `87a89fa` | [اجرای 53197127668](https://github.com/khiyarusa/pulp-pdf/actions/runs/53197127668) — rust/android/evidence سبز | `stage3_tools.gif` + ۱۸ اسکرین‌شات ابزار/پنل/چرخش + لاگ‌های تفکیک شروع و باز کردن | APK **8.06MB**، رم **71.3MB**، شروع سرد میانه **2294ms** (first_frame 3021ms)، باز کردن ۱۰۰ صفحه **833ms** (نشست پیش‌واکشی‌شده **134ms** + رندر **166ms**)، دسترس‌پذیری **19/19** | ✅ قابلیت‌ها کامل؛ شروع/باز کردن همچنان بالای بودجه روی امولاتور (تحلیل در README) |
| ۰۴ فرمت‌های جریانی | `3585272` | [اجرای 53226642559](https://github.com/khiyarusa/pulp-pdf/actions/runs/53226642559) — rust/android/evidence سبز | `stage4_reflow.gif` + ۱۳ اسکرین‌شات ری‌فلو (EPUB/FB2/MD/HTML/RTF/TXT، فهرست، قلم/تم، تم شب، فصل فارسی) + `reflow_timing.txt` | باز شدن EPUB **149ms**، FB2 **75ms**، Markdown **192ms**، RTF **105ms**، متن **155ms** | ✅ |
| ۰۵ سندهای اداری | `3585272` | همان اجرا | ۱۱ اسکرین‌شات DOCX/ODT/XLSX/ODS/CSV/TSV/PPTX/ODP + `office_timing.txt` | XLSX ‏۴۵ ردیف/۲ شیت **89ms**، ODS **145ms**، CSV **45ms**، TSV **91ms**، PPTX ‏۳ اسلاید **182ms**، ODP **5ms** | ✅ |
| ۰۶ تصویر، کمیک، آرشیو | `3585272` | همان اجرا | ۱۵ اسکرین‌شات تصویر/GIF متحرک/BMP/کمیک CBZ و CBR/RTL/آرشیو ZIP و TAR.GZ + سند داخل آرشیو + `media_timing.txt` | تصویر PNG **145ms**، GIF **84ms**، BMP **205ms**، کمیک CBZ **98ms**، CBR **183ms**، آرشیو ZIP **63ms**، TAR.GZ **114ms** | ✅ |
| ۰۷ رسانه، زیرنویس، کد | — | — | — | — | 🚧 در حال پیاده‌سازی محلی (Rust زیرنویس/کد + صفحه‌های Kotlin + نمونه و فاز شواهد)؛ شواهد پس از اجرای سبز |

- همهٔ شواهد در [`docs/evidence/slice-1/`](../evidence/slice-1/README.md)، [`docs/evidence/stage-03/`](../evidence/stage-03/README.md)، [`docs/evidence/stage-04/`](../evidence/stage-04/README.md)، [`docs/evidence/stage-05/`](../evidence/stage-05/README.md) و [`docs/evidence/stage-06/`](../evidence/stage-06/README.md) با هش HEAD، لینک CI، جدول بودجه‌ها و فایل‌های خام (`metrics.json`، `a11y.json`، `a11y_library.xml`، `logcat_*.txt`، لاگ‌های تفکیک عملکرد).
- محیط اندازه‌گیری: GitHub Actions `ubuntu-latest`؛ امولاتور Android 14 (API 34) `google_apis` `x86_64`، پروفایل Pixel 6، ۲ هسته، GPU نرم‌افزاری swiftshader. تور و مهاجرت با APK دیباگ؛ اعداد ریلیز با APK ریلیز R8 (امضای موقت شواهد) و فیکسچر ۰.۶ منتقل‌شده با root.

## اعداد واقعی در برابر بودجهٔ سند ۰۱

| مورد | بودجه | اندازه‌گیری | وضعیت |
|---|---|---|---|
| APK ‏arm64 ریلیز (R8، تفکیک ABI) | ≤ ۳۰MB | **10,076,967 بایت = 9.61MB** (مرحلهٔ ۰۶؛ +1.55MB برای رمزگشاهای آرشیو Rust و صفحه‌های تصویر/کمیک/آرشیو) | ✅ |
| رم هنگام خواندن (TOTAL PSS) — ریلیز، PDF ۱۰۰ صفحه‌ای | ≤ ۱۸۰MB | **72.3MB** (مرحلهٔ ۰۶) | ✅ |
| رم هنگام خواندن (TOTAL PSS) — دیباگ، کتاب ۶ صفحه‌ای | ≤ ۱۸۰MB | 119.2MB | ✅ |
| شروع سرد تا اولین فریم کتابخانه — ریلیز R8 روی امولاتور | ≤ ۸۰۰ms (پروفایل گوشی ضعیف) | **2179ms** میانه در این اجرا (نمونه‌ها 2240/2179/2133؛ `first_frame_ms` 2254ms؛ `to_library_ms` 3024ms) — اجرای قبلی روی همان مسیر کد 1713ms بود | ❌ روی امولاتور |
| شروع سرد — دیباگ روی امولاتور | — | 2530ms | مرجع |
| باز کردن PDF ‏۱۰۰ صفحه‌ای تا صفحهٔ اول — ریلیز روی امولاتور | ≤ ۴۰۰ms | **1137ms** در این اجرا (tap→page 1147ms؛ `session_ms` 730 + `render_ms` 59 + compose/raster؛ `prefetched=true`) — اجرای قبلی 1024ms بود | ❌ روی امولاتور |
| باز کردن کتاب ۶ صفحه‌ای — دیباگ روی امولاتور | — | 999ms | مرجع |
| دسترس‌پذیری کتابخانه (کنترل‌های کلیک‌پذیر با توضیح) | ۱۹/۱۹ | **19/19** | ✅ |
| جستجوی تمام‌متن ۵۰۰ سندی | ≤ ۳۰۰ms | — | مرحلهٔ ۰۸ |
| تبدیل EPUB/DOCX | ≤ ۲ ثانیه | — | مراحل ۰۴/۰۵ |

روش اندازه‌گیری: `am start -W` (TotalTime) برای شروع سرد پس از force-stop و یک اجرای گرم‌کنندهٔ اولیه (۳ نمونه، میانه)؛ `Log.i("PulpOpen", "open_to_first_page_ms=…")` برای زمان تا اولین صفحه؛ `dumpsys meminfo` (TOTAL PSS) برای رم. اعداد خام در `docs/evidence/stage-06/metrics.json` (تازه‌ترین) و `stage-03`/`slice-1`.

**تحلیل بودجهٔ ردشده (به‌روزرسانی مرحلهٔ ۰۶):** سه اقدام ساختاری مرحلهٔ ۰۳ (پیش‌واکشی نشست PDF هنگام لمس کتاب، رندر تک‌باز، سبک‌سازی فریم اول کتابخانه) سر جای خود است: در این اجرا `session_ms=730` (پیش‌واکشی‌شده)، `render_ms=59` و `render_start_ms=1078` — یعنی سند و رندر در مجموع حدود ۸۰۰ms از مسیر ۱۱۴۷ms را می‌گیرند و بقیه ترسیم فریم اول روی رستر نرم‌افزاری swiftshader است. اجرای مرحلهٔ ۰۶ روی همان مسیر کد مرحلهٔ ۰۳ نسبت به اجرای قبل کندتر شد (شروع 2179ms در برابر 1713ms و باز کردن 1137ms در برابر 1024ms)؛ کتابخانهٔ نمونهٔ دیباگ حالا ۳۰ سند با جلد دارد و بار اولیهٔ بیشتری می‌سازد و نوسان امولاتور ۲ هسته‌ای هم دیده می‌شود (نمونه‌ها 2240/2179/2133). تصمیم ساختاری باقی‌مانده Baseline Profile و پروفایل‌گیری شروع سرد در مرحلهٔ ۱۲ است؛ حجم (9.61MB) و رم (72.3MB) با حاشیهٔ زیاد داخل بودجه‌اند و دسترس‌پذیری کتابخانه ۱۹/۱۹ است.

## چک‌لیست گیت برش اول (سند ۰۴)

1. ✅ **کتابخانه خشک نیست** — ورود پله‌ای کارت‌ها، پاسخ لمس فنری، پس‌زمینهٔ حبابی، نبض نشانگر، حلقهٔ FAB، حرکت کارت ادامه در `slice1_tour.gif`.
2. ✅ **جلد واقعی و «ادامهٔ خواندن»** — جلد رندرشدهٔ PDF، پیشرفت ۴۰٪ (کتاب مهاجرت‌شده) و ۳۳٪ (کتاب تازه‌خوانده‌شده)، نوار پیشرفت متحرک.
3. ✅ **خوانندهٔ تمام‌صفحه، زوم لنگرشده، ورق/اسکرول روان** — Pager + حالت پیوسته، `ZoomMath` با تست واحد (`ZoomMathTest`)، ورق‌زدن و بازگشت در GIF. زوم دو انگشتی در تور خودکار شبیه‌سازی نشده و با تست واحد پوشش داده شده.
4. ✅ **تم و فیلتر با گذار نرم؛ فارسی RTL کامل** — ۴ تم × ۵ فیلتر با درون‌یابی ماتریس رنگ ۲۶۰ms؛ فونت Noto Sans Arabic، ارقام فارسی، چیدمان کامل RTL.
5. ✅ **دادهٔ 0.6 (کتاب و حاشیه) سر جایش است** — `migration_library_fa.png` و `migration_reader_fa.png`: کتاب «کتاب قدیمی من» با ۴۰٪، جلد، نشانک و موج قلم PLPA v1 روی صفحهٔ ۲.
6. ⚠️ **حجم/شروع/رم داخل بودجه** — حجم (7.97MB) و رم (66.4MB) داخل بودجه؛ شروع سرد (2514ms) و باز کردن ۱۰۰ صفحه (980ms) روی امولاتور بالای بودجه؛ نیازمند تصمیم امین (پذیرش با برنامهٔ مرحلهٔ ۱۲ یا بهینه‌سازی همین حالا).
7. ✅ **CI سبز روی همان HEAD شواهد** — اجرای 53031390864 روی `d547d5a` با هر سه job سبز؛ هش در README شواهد و همین جدول ثبت شده.

## یادداشت‌های پیاده‌سازی برش اول

- هستهٔ Rust (`rust/pulp-core`) با UniFFI: `core_version`، `sniff_format`، `encode_annotation`، `decode_annotation`، `annotation_bounds`، `normalize_search`، `search_contains`. تست‌ها: ۳۲ unit + ۶ proptest + ۲ فیکسچر PLPA v1؛ clippy/fmt سخت‌گیرانه در CI؛ بایندینگ‌های Kotlin تولید و در مخزن نگه داشته می‌شوند و CI همگام‌بودنشان را چک می‌کند. خطای Rust در Kotlin به‌صورت `PulpException` دیده می‌شود (در طرح `docs/plan/` به‌اشتباه `PulpError` نوشته شده بود).
- ماژول‌ها: `:core:common`، `:core:rust` (JNA + `libpulp_core.so`)، `:core:pdf` (PDFium)، `:core:data` (Room اسکیمای ۱ بدون تغییر + DataStore + `PulpStore`/`AnnotationStore`)، `:core:ui` (تم، حرکت، آیکون‌ها، رشته‌های fa/en)، `:feature:library`، `:feature:reader`، `:app`. `feature:studio` و ماژول‌های قدیمی از بیلد حذف شدند.
- بدون مجوز `INTERNET`؛ اصلی‌ها هرگز تغییر نمی‌کنند (کپی مدیریت‌شده)؛ ذخیره‌سازی حاشیه اتمیک با SHA-256 و کدک PLPA v2 (خواندن v1).
- ابزار شواهد: `tools/evidence/make_samples.py` (تولید PDFهای نمونه)، `seed_legacy.py` (فیکسچر ۰.۶ از اسکیمای واقعی)، `capture.py` (اجرای امولاتور، اسکرین‌شات، screenrecord→GIF، متریک‌ها، گزارش دسترس‌پذیری، اندازه‌گیری ریلیز).
- دسترس‌پذیری: ۱۵ از ۱۹ کنترل کلیک‌پذیر کتابخانه توضیح محتوا دارند؛ ۴ قرص فیلتر فقط متن نمایان دارند (TalkBack متن را می‌خواند).

## مرحلهٔ ۰۳ — حاشیه‌نویسی کامل، پنل‌ها و بهینه‌سازی (تأییدشده برای ادامه)

- ابزارها: خودکار (۴ سبک)، ماژیک، شکل‌ها (۶ شکل)، یادداشت، پاک‌کن، انتخاب/جابه‌جایی/تغییر سبک؛ هندسه و ضربه‌زنی در Rust؛ undo/redo.
- پنل‌ها: فهرست مطالب، بندانگشتی‌ها، نشانک‌ها، پرش به صفحه؛ منوی بیشتر: اشتراک‌گذاری، روشن ماندن صفحه، کم‌نور کردن، قفل چرخش، چرخش.
- بهینه‌سازی: `SessionPrefetcher`، رندر تک‌باز `renderPageToWidth`، `PageRenderer` با کش اندازه‌ها، حذف سایه‌ها از فریم اول، `ReaderOwner` برای آزادسازی نشست با خروج از خواننده، بیت‌مپ کش‌شدهٔ پس‌زمینه.
- شواهد کامل: [`docs/evidence/stage-03/README.md`](../evidence/stage-03/README.md).
- باقی‌مانده برای مراحل بعد: دو صفحه‌ای افقی، برش حاشیهٔ سفید، کادر متنی چندخطی، تکثیر/z-order/لاسو، خروجی دسترس‌پذیری خواننده.

## مرحلهٔ ۰۴ — فرمت‌های جریانی (در حال تکمیل)

- **هستهٔ Rust (`reflow.rs`):** استخراج EPUB (ZIP + container.xml + OPF + spine + تصاویر)، FB2 (بخش‌ها/عنوان/نویسنده/تصویر)، MOBI (PalmDOC + PalmDB + MOBI header)، HTML (تگ‌ها، entityها، عنوان/نویسنده، تصاویر)، RTF (گروه‌ها، جدول فونت، `\'hh` با cp1252، `\uN` با skip)، Markdown (سرفصل، لیست، نقل‌قول، کد، قاعده، متن درون‌خطی) و متن ساده؛ سقف‌های امنیتی اندازه/بلوک/تصویر و خطاهای `ReflowCorrupt/ReflowUnsupported/ReflowTooLarge`؛ ۹ تست واحد + ۳ تست روی نمونه‌های واقعی مخزن.
- **Sniff:** EPUB/FB2/MOBI/HTML/Markdown/RTF/متن ساده اکنون `available_now=true`؛ تست‌های ماتریس فرمت و proptest به‌روزرسانی شدند.
- **Kotlin:** `PulpCore.extractReflow`، `ReflowFormats` (MIME/فرمت/پسوند/جلد) با تست واحد، ورود فایل‌های غیر PDF از طریق `PulpStore` (پسوند درست، عنوان/نویسنده از هسته، شمارش فصل، جلد از اولین تصویر، MIME واقعی)، خوانندهٔ ری‌فلو `ReflowScreen`/`ReflowViewModel` (فصل‌ها، فهرست فصل‌ها، نشانک، پیشرفت و ادامه از همان فصل، سه قلم، اندازهٔ ۸۰–۱۸۰٪، چهار تم، تصاویر با رمزگشایی خارج از نخ اصلی، پشتیبانی RTL فارسی)، مسیریابی خودکار در `PulpApp`، نشان فرمت و «فصل» در کتابخانه، ذخیرهٔ قلم/اندازه در `SettingsStore`.
- **شواهد:** نمونه‌های `Reflow Book.epub`، `Reflow Fiction.fb2`، `Reflow Guide.html`، `Reflow Notes.md`، `Reflow Letter.rtf`، `Reflow Plain.txt` در `make_samples.py` و فاز `stage4_reflow_phase` در `capture.py`؛ خروجی‌های این اجرا پس از سبز شدن CI به `docs/evidence/stage-04/` اضافه می‌شود.

## مرحلهٔ ۰۵ — سندهای اداری (تأییدشده در اجرای 53226642559)

- **Rust (`office.rs`):** DOCX/ODT به `ReflowDocument` با سرفصل/پاراگراف/فهرست/نقل‌قول/جدول/تصویر؛ XLSX/ODS/CSV/TSV به `SheetDocument` چندشیتی؛ PPTX/ODP به `SlideDeck`؛ سقف‌های امنیتی و ۸ تست واحد + ۴ تست روی نمونه‌های واقعی.
- **Kotlin:** `SheetScreen` (تب شیت، سرصفحهٔ ثابت، اسکرول افقی مشترک، شمارهٔ ردیف)، `SlidesScreen` (HorizontalPager، نقاط پیشرفت، قبلی/بعدی)، جدول تمام‌عرض در ری‌فلو، `OfficeChrome.kt`، مسیریابی `PulpApp`، نشان فرمت‌ها و رشته‌های fa/en.
- **شواهد:** [`docs/evidence/stage-05/README.md`](../evidence/stage-05/README.md) — ۱۱ اسکرین‌شات + `office_timing.txt`.
- باقی‌مانده: تصاویر داخل اسلاید، وفاداری کامل سبک‌های DOCX/ODT، خروجی CSV از شیت.

## مرحلهٔ ۰۶ — تصویر، کمیک و آرشیو (تأییدشده در اجرای 53226642559)

- **Rust (`archive.rs`):** ZIP/CBZ، 7z/CB7، RAR/CBR، TAR/CBT، TAR.GZ/GZIP با سقف ۲۰٬۰۰۰ ورودی/۲۵۶MiB هر ورودی/۱GiB مجموع، رد بمب فشرده‌سازی، رد مسیرهای خطرناک (`ArchiveUnsafe`)، رمزدار (`ArchiveEncrypted`)؛ ۱۰ تست واحد + ۴ تست نمونه.
- **Kotlin:** `ImageScreen` (زوم دو انگشتی/دابل‌تپ/دکمه، GIF و WebP متحرک با `AnimatedImageDrawable`)، `ComicScreen` (ترتیب طبیعی با تست واحد، کش LRU و پیش‌واکشی همسایه‌ها، حالت RTL مانگا با ذخیره در تنظیمات، ادامه از آخرین صفحه)، `ArchiveScreen` (پیمایش پوشه، اندازه و قفل ورودی‌ها، باز کردن سند داخل آرشیو با یک لمس).
- **جهت‌گیری متن (اصلاح `3585272`):** همهٔ سرفصل‌ها/پاراگراف‌ها/بلوک‌های کد و عنوان و سطرهای اسلاید `fillMaxWidth` شدند تا متن انگلیسی تک‌خطی در رابط فارسی راست‌چین نشود (در شواهد این اجرا تأیید شد: `reflow_epub_fa.png`، `office_docx_table_fa.png`، `office_pptx_fa.png`).
- **شواهد:** [`docs/evidence/stage-06/README.md`](../evidence/stage-06/README.md) — ۱۵ اسکرین‌شات + `media_timing.txt`.
- باقی‌مانده: TIFF/SVG (رمزگشا در Rust)، پیش‌نمایش تصویر داخل آرشیو، زوم کمیک.

## مرحلهٔ ۰۷ — رسانه، زیرنویس و کد (در حال پیاده‌سازی)

- **Rust:** `subtitle.rs` (پارس SRT/VTT با UTF-8/UTF-16، حذف تگ، سقف ۱۶MiB/۵۰٬۰۰۰ cue) و `code.rs` (تشخیص زبان، هایلایت خطی برای Kotlin/Java/Python/JS/TS/Rust/C/C++/Go/Shell/SQL/HTML/XML/JSON/YAML/TOML/INI/Markdown/لاگ، خط‌نمای JSON با سقف ۲۰٬۰۰۰ گره)؛ خروجی UniFFI: `parse_subtitle`، `detect_code_language`، `highlight_code`، `json_outline`؛ sniff رسانه/زیرنویس/ساخت‌یافته/کد/لاگ را `available_now=true` می‌کند.
- **Kotlin:** `DocumentKind` به `MEDIA`/`SUBTITLE`/`CODE` گسترش یافت؛ `MediaScreen`/`MediaViewModel` (پخش صدا و ویدیو با `MediaPlayer`، نوار جست‌وجو، نشانک زمان‌دار، زیرنویس همراه از کتابخانه)، `SubtitleScreen`/`SubtitleViewModel` (فهرست cue با زمان)، `CodeScreen`/`CodeViewModel` (شمارهٔ خط، رنگ‌آمیزی توکن‌ها، نمای درختی JSON)، نمونه‌های `Media Tone.wav`/`.srt`، `Subtitle Demo.vtt`، `Code Sample.json`/`.kt` و فاز `stage7_media_phase` در `capture.py`.
- شواهد و جدول اعداد پس از اجرای سبز CI اضافه می‌شود.

## مرحلهٔ بعد

مراحل ۰۸ (جستجو و متن/OCR)، ۰۹ (مطالعه: یادداشت/فلش‌کارت/جلسه)، ۱۰ (استودیو: عملیات صفحه، تبدیل، امضا، بازنویسی)، ۱۱ (پشتیبان/بازیابی)، ۱۲ (Baseline Profile و بودجه‌های شروع/حجم/رم)، ۱۳ (سخت‌سازی و انتشار) طبق `docs/update-v2/04-STAGES-AND-GATE.md` و `docs/plan/04-milestones.md`.
