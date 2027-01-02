package dev.pumpkinlabs.pulp.core.ui.i18n

import androidx.compose.runtime.compositionLocalOf
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.rust.FormatCategory
import dev.pumpkinlabs.pulp.core.rust.FormatInfo

/** Bilingual (Persian first + English) string catalogue. */
interface PulpStrings {
    val language: AppLanguage
    val isRtl: Boolean get() = language == AppLanguage.FA

    fun num(value: Int): String
    fun num(value: Long): String = num(value.toInt())

    // Library
    val libraryTitle: String
    val librarySubtitleOne: String
    val librarySubtitleMany: String
    fun librarySubtitle(count: Int, reading: Int): String
    val searchPlaceholder: String
    val clearSearch: String
    val continueReading: String
    val startReading: String
    val continueAction: String
    val filterAll: String
    val filterReading: String
    val filterFavorites: String
    val filterFinished: String
    val sortLabel: String
    val sortRecentRead: String
    val sortRecentAdded: String
    val sortTitle: String
    val sortProgress: String
    val viewGrid: String
    val viewList: String
    val emptyTitle: String
    val emptyBody: String
    val emptyAction: String
    val addDocument: String
    val importing: String
    val importUnsupportedTitle: String
    val importFailed: String
    val openAction: String
    val deleteAction: String
    val deletedToast: String
    val undoAction: String
    val restoredToast: String
    val favoriteAdd: String
    val favoriteRemove: String
    val closeAction: String
    val switchLanguage: String
    val toggleAppearance: String
    val pagesUnit: String
    fun pagesCount(count: Int): String
    fun readPercent(progress: Float): String
    val noResultsTitle: String
    val noResultsBody: String
    val formatBadgePdf: String
    val libraryEmptyHint: String
    val swipeFavoriteHint: String
    val swipeDeleteHint: String
    fun formatLabel(info: FormatInfo): String

    // Rejection
    fun rejectionTitle(info: FormatInfo): String
    fun rejectionBody(info: FormatInfo): String
    fun rejectionSuggestion(info: FormatInfo): String

    // Reader
    val backAction: String
    val readerLoading: String
    val bookmarkAction: String
    val bookmarkAdded: String
    val bookmarkRemoved: String
    val penAction: String
    val penDone: String
    val paletteAction: String
    val readingThemeTitle: String
    val themePaper: String
    val themeSepia: String
    val themeNight: String
    val themeAmoled: String
    val pageFilterTitle: String
    val filterNormal: String
    val filterNightSoft: String
    val filterInvert: String
    val filterGrayscale: String
    val filterSepia: String
    val modePaged: String
    val modeContinuous: String
    val inkColorsLabel: String
    val strokeWidthLabel: String
    val undoActionShort: String
    val redoActionShort: String
    val pageIndicatorPrefix: String
    val ofWord: String
    val prevPage: String
    val nextPage: String
    val errorTitle: String
    val errorNotFound: String
    val errorCorrupt: String
    val errorTooLarge: String
    val errorOpenFailed: String
    val errorStorage: String
    val tryAgain: String
    val backToLibrary: String
    val passwordTitle: String
    val passwordHint: String
    val passwordWrong: String
    val unlockAction: String
    val toggleChrome: String
    fun pageContentDescription(page: Int, total: Int): String
    fun corruptAnnotationsSkipped(count: Int): String
    val annotationsSaved: String
    val readerProgressLabel: String
    val recentSearchHint: String
    val madeBy: String
    val pageLabel: String

    // Reader tools, shapes, notes and zoom (stage 03)
    val toolPen: String
    val toolHighlighter: String
    val toolEraser: String
    val toolShapes: String
    val toolText: String
    val toolSelect: String
    val penStyleBallpoint: String
    val penStyleFine: String
    val penStylePencil: String
    val penStyleBrush: String
    val penStyleMarker: String
    val shapeLine: String
    val shapeArrow: String
    val shapeRect: String
    val shapeRoundedRect: String
    val shapeEllipse: String
    val shapeTriangle: String
    val zoomIn: String
    val zoomOut: String
    val zoomReset: String
    val zoomFitWidth: String
    val zoomFitPage: String
    val noteTitle: String
    val noteHint: String
    val saveAction: String
    val cancelAction: String
    val annotationDeleted: String
    val selectionHint: String
    fun zoomPercent(percent: Int): String

    // Reader panels, page jump and reading comfort (stage 03)
    val contentsAction: String
    val outlineTitle: String
    val thumbnailsTitle: String
    val bookmarksTitle: String
    val moreActions: String
    val pageJumpTitle: String
    val pageJumpHint: String
    val goAction: String
    val shareAction: String
    val keepAwakeAction: String
    val dimAction: String
    val orientationLockAction: String
    val rotateAction: String
    val noOutline: String
    val noBookmarks: String
    val loadingOutline: String
    val outlineUntitled: String

    // Reflowable documents: EPUB, FB2, MOBI, HTML, RTF, Markdown and plain text (stage 04)
    val reflowTypefaceTitle: String
    val reflowFontSerif: String
    val reflowFontSans: String
    val reflowFontMono: String
    val reflowFontSmaller: String
    val reflowFontLarger: String
    val reflowFontReset: String
    val reflowChapterWord: String
    val reflowImageMissing: String
    fun reflowChapterOf(current: Int, total: Int): String
    fun chaptersCount(count: Int): String
    fun formatBadgeFor(mimeType: String?): String

    // Office documents: spreadsheets and slides (stage 05)
    fun sheetsCount(count: Int): String
    fun slidesCount(count: Int): String
    fun slideOf(current: Int, total: Int): String
    val emptySheet: String
    val rowLabel: String
    val sheetLabel: String
    val slideWord: String

    // Media, comics and archives (stage 06)
    fun pageOf(current: Int, total: Int): String
    fun filesCount(count: Int): String
    val imageWord: String
    val archiveWord: String
    val rtlReading: String
    val archiveEmpty: String
    val archiveOpenFailed: String

    // Media, subtitles and code (stage 07)
    val mediaWord: String
    val subtitleWord: String
    val codeWord: String
    val playAction: String
    val pauseAction: String
    val subtitlesAction: String
    val jsonTreeAction: String
    val codeTextAction: String
    val emptyCode: String
    fun cuesCount(count: Int): String
    fun linesCount(count: Int): String
    fun clock(totalSeconds: Int): String

    // Full-text search (stage 08)
    val textResultsTitle: String
    fun pageNumberLabel(page: Int): String
    val searchInDocument: String
    val searchDocPlaceholder: String
    val searchNoResults: String
    val searchBusy: String
    val copyAction: String
    val copiedToast: String
    val linkTitle: String

    // Study tools (stage 09)
    val studyTitle: String
    val studyCardsTab: String
    val studyNotesTab: String
    val studyStatsTab: String
    val studyExportTab: String
    val studyReviewAction: String
    val studyAddCard: String
    val studyAddNote: String
    val studyRevealAction: String
    val studyRateAgain: String
    val studyRateHard: String
    val studyRateGood: String
    val studyRateEasy: String
    val studyCardFront: String
    val studyCardBack: String
    val studyNoteTitle: String
    val studyNoteBody: String
    val studyExportMd: String
    val studyExportCsv: String
    val studyExportHint: String
    val studyNoCards: String
    val studyNoNotes: String
    val studyExportDone: String
    val studyExportEmpty: String
    val studyTotalLabel: String
    val studyTodayLabel: String
    val studyStreakLabel: String
    val studyActiveDaysLabel: String
    val studyCardsLabel: String
    fun studyDueLabel(count: Int): String
    fun studyCardProgress(current: Int, total: Int): String
    fun daysCount(days: Int): String

    // Studio (stage 10)
    val studioTitle: String
    val studioPagesTab: String
    val studioDocTab: String
    val studioExportTab: String
    val studioRedactTab: String
    val studioFormsTab: String
    val studioRotateLeft: String
    val studioRotateRight: String
    val studioDelete: String
    val studioDuplicate: String
    val studioMoveEarlier: String
    val studioMoveLater: String
    val studioAddBlank: String
    val studioMergePdf: String
    val studioAddImage: String
    val studioExtract: String
    val studioUndo: String
    val studioReset: String
    val studioSaveCopy: String
    val studioShare: String
    val studioSelectHint: String
    val studioBlankPage: String
    val studioSaved: String
    val studioExporting: String
    val studioMetadataTitle: String
    val studioMetaTitleField: String
    val studioMetaAuthorField: String
    val studioMetaSubjectField: String
    val studioMetaKeywordsField: String
    val studioMetaSave: String
    val studioEncryptTitle: String
    val studioPasswordUser: String
    val studioPasswordOwner: String
    val studioEncryptSave: String
    val studioFlattenTitle: String
    val studioFlattenSave: String
    val studioExportTitle: String
    val studioExportText: String
    val studioExportImages: String
    val studioCompressTitle: String
    val studioCompressDpi: String
    val studioCompressQuality: String
    val studioCompressSave: String
    val studioRedactTitle: String
    val studioRedactHint: String
    val studioRedactClear: String
    val studioRedactSave: String
    val studioFormsTitle: String
    val studioFormsEmpty: String
    val studioFormsFlatten: String
    val studioFormsSave: String
    val studioPasswordNeeded: String
    val studioError: String
    fun studioPageLabel(page: Int): String
    fun studioSelectedCount(count: Int): String
    fun studioCompressDone(before: Long, after: Long): String
    fun studioRedactDone(removed: Boolean): String
    fun studioFormDone(filled: Int): String

    // Backup & restore (stage 11)
    val backupTitle: String
    val backupCreate: String
    val backupIncludeDocs: String
    val backupEncryptToggle: String
    val backupPassphrase: String
    val backupShare: String
    val backupFilesTitle: String
    val backupNoFiles: String
    val backupPreviewTitle: String
    val backupRestore: String
    val backupRestoreReplace: String
    val backupCreated: String
    val backupRestored: String
    val backupEncryptedBadge: String
    val backupError: String
    val backupHistoryTitle: String
    fun backupSummary(docs: Int, annotations: Int, notes: Int, cards: Int): String
    fun backupValid(valid: Boolean): String
}

private fun formatBadge(mimeType: String?): String = when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
    "application/epub+zip" -> "EPUB"
    "application/x-fictionbook+xml", "application/fb2+xml" -> "FB2"
    "application/x-mobipocket-ebook" -> "MOBI"
    "text/html", "application/xhtml+xml" -> "HTML"
    "text/markdown", "text/x-markdown" -> "MD"
    "application/rtf", "text/rtf" -> "RTF"
    "text/plain" -> "TXT"
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "DOCX"
    "application/vnd.oasis.opendocument.text" -> "ODT"
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "XLSX"
    "application/vnd.oasis.opendocument.spreadsheet" -> "ODS"
    "text/csv", "application/csv" -> "CSV"
    "text/tab-separated-values" -> "TSV"
    "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "PPTX"
    "application/vnd.oasis.opendocument.presentation" -> "ODP"
    "image/jpeg", "image/jpg" -> "JPG"
    "image/png" -> "PNG"
    "image/webp" -> "WEBP"
    "image/gif" -> "GIF"
    "image/bmp" -> "BMP"
    "image/heic", "image/heif" -> "HEIC"
    "image/avif" -> "AVIF"
    "application/vnd.comicbook+zip" -> "CBZ"
    "application/vnd.comicbook-rar" -> "CBR"
    "application/x-cb7" -> "CB7"
    "application/x-cbt" -> "CBT"
    "application/zip", "application/x-zip-compressed" -> "ZIP"
    "application/vnd.rar", "application/x-rar-compressed" -> "RAR"
    "application/x-7z-compressed" -> "7Z"
    "application/x-tar" -> "TAR"
    "application/x-compressed-tar" -> "TGZ"
    "application/gzip", "application/x-gzip" -> "GZ"
    "audio/mpeg" -> "MP3"
    "audio/mp4", "audio/x-m4a" -> "M4A"
    "audio/ogg", "application/ogg" -> "OGG"
    "audio/opus" -> "OPUS"
    "audio/wav", "audio/x-wav" -> "WAV"
    "audio/flac", "audio/x-flac" -> "FLAC"
    "audio/amr" -> "AMR"
    "video/mp4" -> "MP4"
    "video/x-matroska" -> "MKV"
    "video/webm" -> "WEBM"
    "video/3gpp" -> "3GP"
    "video/quicktime" -> "MOV"
    "application/x-subrip", "text/srt" -> "SRT"
    "text/vtt" -> "VTT"
    "application/json", "text/json" -> "JSON"
    "application/xml", "text/xml" -> "XML"
    "application/yaml", "text/yaml", "application/x-yaml" -> "YAML"
    "application/toml" -> "TOML"
    "application/x-config" -> "CONF"
    "text/x-log" -> "LOG"
    "text/x-code" -> "CODE"
    else -> "PDF"
}

private fun toPersianDigits(text: String): String = buildString(text.length) {
    for (ch in text) append(if (ch in '0'..'9') '۰' + (ch - '0') else ch)
}

class FaStrings : PulpStrings {
    override val language = AppLanguage.FA
    override fun num(value: Int): String = toPersianDigits(value.toString())

    override val libraryTitle = "کتابخانهٔ من"
    override val librarySubtitleOne = "کتاب"
    override val librarySubtitleMany = "کتاب"
    override fun librarySubtitle(count: Int, reading: Int): String =
        if (reading > 0) "${num(count)} کتاب · ${num(reading)} در حال خواندن" else "${num(count)} کتاب"

    override val searchPlaceholder = "جستجو در کتاب‌ها…"
    override val clearSearch = "پاک کردن جستجو"
    override val continueReading = "ادامهٔ خواندن"
    override val startReading = "شروع خواندن"
    override val continueAction = "ادامه"
    override val filterAll = "همه"
    override val filterReading = "در حال خواندن"
    override val filterFavorites = "محبوب‌ها"
    override val filterFinished = "تمام‌شده"
    override val sortLabel = "مرتب‌سازی"
    override val sortRecentRead = "آخرین مطالعه"
    override val sortRecentAdded = "تازه اضافه‌شده"
    override val sortTitle = "عنوان"
    override val sortProgress = "بیشترین پیشرفت"
    override val viewGrid = "نمای قفسه"
    override val viewList = "نمای فهرست"
    override val emptyTitle = "کتابخانه‌ات خالی است"
    override val emptyBody = "اولین PDF‌ات را اضافه کن و از خواندنش لذت ببر."
    override val emptyAction = "افزودن PDF"
    override val addDocument = "افزودن"
    override val importing = "در حال افزودن…"
    override val importUnsupportedTitle = "این فایل باز نمی‌شود"
    override val importFailed = "افزودن فایل ممکن نشد."
    override val openAction = "باز کردن"
    override val deleteAction = "حذف"
    override val deletedToast = "حذف شد"
    override val undoAction = "بازگردانی"
    override val restoredToast = "بازگردانده شد"
    override val favoriteAdd = "افزودن به محبوب‌ها"
    override val favoriteRemove = "حذف از محبوب‌ها"
    override val closeAction = "بستن"
    override val switchLanguage = "تغییر زبان"
    override val toggleAppearance = "تغییر پوسته"
    override val pagesUnit = "صفحه"
    override fun pagesCount(count: Int): String = "${num(count)} صفحه"
    override fun readPercent(progress: Float): String = "${num((progress * 100).toInt())}٪"
    override val noResultsTitle = "چیزی پیدا نشد"
    override val noResultsBody = "با عبارت دیگری امتحان کن."
    override val formatBadgePdf = "PDF"
    override val libraryEmptyHint = "فایل‌های PDF را می‌توانی از همین‌جا اضافه کنی"
    override val swipeFavoriteHint = "محبوب"
    override val swipeDeleteHint = "حذف"
    override fun formatLabel(info: FormatInfo): String = info.label

    override fun rejectionTitle(info: FormatInfo): String = when (info.rejection) {
        "empty" -> "فایل خالی است"
        "executable" -> "این یک برنامه است"
        "drm" -> "فایل محافظت‌شده"
        "disk_image" -> "ایمیج دیسک"
        "unknown" -> "نوع فایل ناشناخته"
        else -> importUnsupportedTitle
    }

    override fun rejectionBody(info: FormatInfo): String = when (info.rejection) {
        "empty" -> "این فایل هیچ محتوایی ندارد."
        "executable" -> "این فایل یک برنامهٔ اجرایی است، نه سند؛ پالپ آن را اجرا نمی‌کند."
        "drm" -> "این فایل محافظت DRM دارد و پالپ آن را دور نمی‌زند."
        "disk_image" -> "فایل‌های ایمیج دیسک پشتیبانی نمی‌شوند."
        "unknown" -> "پالپ این نوع فایل را نمی‌شناسد."
        "corrupt" -> "این فایل آسیب‌دیده یا ناقص به نظر می‌رسد."
        "later_update" -> when (info.category) {
            FormatCategory.IMAGE -> "تصویرها در به‌روزرسانی بعدی مستقیم باز می‌شوند."
            FormatCategory.REFLOWABLE -> "این قالب کتاب در به‌روزرسانی بعدی مستقیم باز می‌شود."
            FormatCategory.SPREADSHEET -> "فایل‌های جدولی در به‌روزرسانی بعدی مستقیم باز می‌شوند."
            FormatCategory.SLIDES -> "ارائه‌ها در به‌روزرسانی بعدی مستقیم باز می‌شوند."
            FormatCategory.TEXT, FormatCategory.CODE, FormatCategory.STRUCTURED -> "فایل‌های متنی در به‌روزرسانی بعدی مستقیم باز می‌شوند."
            FormatCategory.ARCHIVE, FormatCategory.COMIC -> "آرشیوها در به‌روزرسانی بعدی مستقیم باز می‌شوند."
            FormatCategory.AUDIO, FormatCategory.VIDEO -> "فایل‌های صوتی و تصویری در به‌روزرسانی بعدی پخش می‌شوند."
            else -> "این قالب هنوز در این نسخه پشتیبانی نمی‌شود و در به‌روزرسانی بعدی اضافه می‌شود."
        }
        "unsupported" -> "این قالب هنوز در پالپ پشتیبانی نمی‌شود."
        else -> "این فایل باز نمی‌شود."
    }

    override fun rejectionSuggestion(info: FormatInfo): String = when (info.rejection) {
        "empty", "executable", "drm" -> ""
        else -> "فایل را به PDF تبدیل کن و دوباره اضافه کن."
    }

    override val backAction = "بازگشت"
    override val readerLoading = "در حال آماده‌سازی صفحه…"
    override val bookmarkAction = "نشانک"
    override val bookmarkAdded = "نشانک گذاشته شد"
    override val bookmarkRemoved = "نشانک برداشته شد"
    override val penAction = "قلم"
    override val penDone = "پایان"
    override val paletteAction = "پالت"
    override val readingThemeTitle = "پس‌زمینه"
    override val themePaper = "کاغذ"
    override val themeSepia = "سپیا"
    override val themeNight = "شب"
    override val themeAmoled = "مشکی"
    override val pageFilterTitle = "فیلتر صفحه"
    override val filterNormal = "عادی"
    override val filterNightSoft = "شب ملایم"
    override val filterInvert = "معکوس"
    override val filterGrayscale = "خاکستری"
    override val filterSepia = "سپیا"
    override val modePaged = "صفحه‌ای"
    override val modeContinuous = "پیوسته"
    override val inkColorsLabel = "رنگ جوهر"
    override val strokeWidthLabel = "ضخامت"
    override val undoActionShort = "واگرد"
    override val redoActionShort = "ازنو"
    override val pageIndicatorPrefix = "صفحهٔ"
    override val ofWord = "از"
    override val prevPage = "صفحهٔ قبل"
    override val nextPage = "صفحهٔ بعد"
    override val errorTitle = "باز کردن سند ممکن نشد"
    override val errorNotFound = "فایل دیگر در دسترس نیست."
    override val errorCorrupt = "فایل آسیب‌دیده یا ناقص است."
    override val errorTooLarge = "این فایل برای باز شدن در پالپ خیلی بزرگ است."
    override val errorOpenFailed = "این سند باز نشد."
    override val errorStorage = "ذخیرهٔ فایل ممکن نشد."
    override val tryAgain = "تلاش دوباره"
    override val backToLibrary = "بازگشت به کتابخانه"
    override val passwordTitle = "این PDF رمز دارد"
    override val passwordHint = "رمز را وارد کن"
    override val passwordWrong = "رمز درست نیست؛ دوباره امتحان کن."
    override val unlockAction = "باز کردن"
    override val toggleChrome = "نمایش یا پنهان کردن نوارها"
    override fun pageContentDescription(page: Int, total: Int): String = "صفحهٔ ${num(page)} از ${num(total)}"
    override fun corruptAnnotationsSkipped(count: Int): String = "${num(count)} حاشیهٔ آسیب‌دیده نادیده گرفته شد"
    override val annotationsSaved = "ذخیره شد"
    override val readerProgressLabel = "پیشرفت خواندن"
    override val recentSearchHint = "جستجو"
    override val madeBy = "ساختهٔ پامپکین لبز"
    override val pageLabel = "صفحه"
    override val toolPen = "قلم"
    override val toolHighlighter = "هایلایت"
    override val toolEraser = "پاک‌کن"
    override val toolShapes = "شکل"
    override val toolText = "یادداشت"
    override val toolSelect = "انتخاب"
    override val penStyleBallpoint = "خودکار"
    override val penStyleFine = "نوک‌باریک"
    override val penStylePencil = "مداد"
    override val penStyleBrush = "قلم‌مو"
    override val penStyleMarker = "ماژیک"
    override val shapeLine = "خط"
    override val shapeArrow = "فلش"
    override val shapeRect = "مستطیل"
    override val shapeRoundedRect = "مستطیل گرد"
    override val shapeEllipse = "بیضی"
    override val shapeTriangle = "مثلث"
    override val zoomIn = "بزرگ‌نمایی"
    override val zoomOut = "کوچک‌نمایی"
    override val zoomReset = "بازنشانی بزرگ‌نمایی"
    override val zoomFitWidth = "پرکردن عرض"
    override val zoomFitPage = "تمام صفحه"
    override val noteTitle = "یادداشت صفحه"
    override val noteHint = "متن یادداشت…"
    override val saveAction = "ذخیره"
    override val cancelAction = "انصراف"
    override val annotationDeleted = "حاشیه پاک شد"
    override val selectionHint = "برای جابه‌جایی بکشید"
    override fun zoomPercent(percent: Int): String = "${num(percent)}٪"
    override val contentsAction = "فهرست"
    override val outlineTitle = "فهرست مطالب"
    override val thumbnailsTitle = "صفحه‌ها"
    override val bookmarksTitle = "نشانک‌ها"
    override val moreActions = "بیشتر"
    override val pageJumpTitle = "پرش به صفحه"
    override val pageJumpHint = "شمارهٔ صفحه"
    override val goAction = "برو"
    override val shareAction = "اشتراک‌گذاری"
    override val keepAwakeAction = "روشن ماندن صفحه"
    override val dimAction = "کم‌نور کردن صفحه"
    override val orientationLockAction = "قفل چرخش"
    override val rotateAction = "چرخش صفحه"
    override val noOutline = "این کتاب فهرست مطالب ندارد"
    override val noBookmarks = "هنوز نشانکی نگذاشته‌اید"
    override val loadingOutline = "در حال خواندن فهرست…"
    override val outlineUntitled = "بی‌عنوان"

    override val reflowTypefaceTitle = "قلم و اندازه"
    override val reflowFontSerif = "سریف"
    override val reflowFontSans = "سنس"
    override val reflowFontMono = "مونو"
    override val reflowFontSmaller = "کوچک‌تر"
    override val reflowFontLarger = "بزرگ‌تر"
    override val reflowFontReset = "اندازهٔ پیش‌فرض"
    override val reflowChapterWord = "فصل"
    override val reflowImageMissing = "تصویر در دسترس نیست"
    override fun reflowChapterOf(current: Int, total: Int): String =
        "${reflowChapterWord} ${num(current)} ${ofWord} ${num(total)}"
    override fun chaptersCount(count: Int): String = "${num(count)} فصل"
    override fun formatBadgeFor(mimeType: String?): String = formatBadge(mimeType)
    override fun sheetsCount(count: Int): String = "${num(count)} شیت"
    override fun slidesCount(count: Int): String = "${num(count)} اسلاید"
    override fun slideOf(current: Int, total: Int): String = "اسلاید ${num(current)} ${ofWord} ${num(total)}"
    override val emptySheet = "این شیت خالی است"
    override val rowLabel = "ردیف"
    override val sheetLabel = "شیت"
    override val slideWord = "اسلاید"

    override fun pageOf(current: Int, total: Int): String = "صفحهٔ ${num(current)} ${ofWord} ${num(total)}"
    override fun filesCount(count: Int): String = "${num(count)} فایل"
    override val imageWord = "تصویر"
    override val archiveWord = "آرشیو"
    override val rtlReading = "خواندن راست‌به‌چپ"
    override val archiveEmpty = "این آرشیو خالی است"
    override val archiveOpenFailed = "این فایل داخل آرشیو باز نشد"

    override val mediaWord = "رسانه"
    override val subtitleWord = "زیرنویس"
    override val codeWord = "کد"
    override val playAction = "پخش"
    override val pauseAction = "توقف"
    override val subtitlesAction = "زیرنویس"
    override val jsonTreeAction = "نمای درختی"
    override val codeTextAction = "نمای متن"
    override val emptyCode = "این فایل متنی خالی است"
    override fun cuesCount(count: Int): String = "${num(count)} زیرنویس"
    override fun linesCount(count: Int): String = "${num(count)} خط"
    override fun clock(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val minutes = safe / 60
        val seconds = safe % 60
        return "${num(minutes)}:${num(seconds).padStart(2, '۰')}"
    }

    override val textResultsTitle = "در متن سندها"
    override fun pageNumberLabel(page: Int): String = "صفحهٔ ${num(page)}"
    override val searchInDocument = "جستجو در سند"
    override val searchDocPlaceholder = "جستجو در متن…"
    override val searchNoResults = "چیزی پیدا نشد"
    override val searchBusy = "در حال جستجو…"
    override val copyAction = "کپی"
    override val copiedToast = "کپی شد"
    override val linkTitle = "پیوند"

    override val studyTitle = "مطالعه"
    override val studyCardsTab = "کارت‌ها"
    override val studyNotesTab = "یادداشت‌ها"
    override val studyStatsTab = "آمار"
    override val studyExportTab = "خروجی"
    override val studyReviewAction = "مرور"
    override val studyAddCard = "کارت تازه"
    override val studyAddNote = "یادداشت تازه"
    override val studyRevealAction = "نمایش پاسخ"
    override val studyRateAgain = "دوباره"
    override val studyRateHard = "سخت"
    override val studyRateGood = "خوب"
    override val studyRateEasy = "آسان"
    override val studyCardFront = "روی کارت"
    override val studyCardBack = "پشت کارت"
    override val studyNoteTitle = "عنوان"
    override val studyNoteBody = "متن یادداشت"
    override val studyExportMd = "خروجی Markdown"
    override val studyExportCsv = "خروجی CSV"
    override val studyExportHint = "خروجی در پوشهٔ اشتراک ساخته می‌شود و فایل اصلی دست نمی‌خورد."
    override val studyNoCards = "هنوز کارتی نساخته‌اید"
    override val studyNoNotes = "هنوز یادداشتی ندارید"
    override val studyExportDone = "فایل خروجی آماده شد"
    override val studyExportEmpty = "چیزی برای خروجی نیست"
    override val studyTotalLabel = "زمان کل مطالعه"
    override val studyTodayLabel = "امروز"
    override val studyStreakLabel = "روزهای پیوسته"
    override val studyActiveDaysLabel = "روزهای فعال"
    override val studyCardsLabel = "کارت‌ها"
    override fun studyDueLabel(count: Int): String = "${num(count)} کارت آمادهٔ مرور"
    override fun studyCardProgress(current: Int, total: Int): String = "کارت ${num(current)} از ${num(total)}"
    override fun daysCount(days: Int): String = "${num(days)} روز"
    override val studioTitle = "استودیو"
    override val studioPagesTab = "صفحه‌ها"
    override val studioDocTab = "سند"
    override val studioExportTab = "خروجی"
    override val studioRedactTab = "حذف واقعی"
    override val studioFormsTab = "فرم"
    override val studioRotateLeft = "چرخش چپ"
    override val studioRotateRight = "چرخش راست"
    override val studioDelete = "حذف"
    override val studioDuplicate = "تکثیر"
    override val studioMoveEarlier = "جلو"
    override val studioMoveLater = "عقب"
    override val studioAddBlank = "صفحهٔ خالی"
    override val studioMergePdf = "افزودن PDF"
    override val studioAddImage = "افزودن تصویر"
    override val studioExtract = "استخراج"
    override val studioUndo = "واگرد"
    override val studioReset = "بازنشانی"
    override val studioSaveCopy = "ذخیرهٔ کپی"
    override val studioShare = "اشتراک‌گذاری"
    override val studioSelectHint = "صفحه‌ها را برای ویرایش انتخاب کنید"
    override val studioBlankPage = "صفحهٔ خالی"
    override val studioSaved = "کپی تازه ساخته شد"
    override val studioExporting = "در حال ساخت خروجی…"
    override val studioMetadataTitle = "متادیتا"
    override val studioMetaTitleField = "عنوان"
    override val studioMetaAuthorField = "نویسنده"
    override val studioMetaSubjectField = "موضوع"
    override val studioMetaKeywordsField = "کلیدواژه‌ها"
    override val studioMetaSave = "ذخیرهٔ متادیتا"
    override val studioEncryptTitle = "رمزگذاری"
    override val studioPasswordUser = "رمز کاربر"
    override val studioPasswordOwner = "رمز مالک"
    override val studioEncryptSave = "رمزگذاری و ذخیره"
    override val studioFlattenTitle = "مسطح‌سازی حاشیه‌نویسی"
    override val studioFlattenSave = "خروجی PDF مسطح"
    override val studioExportTitle = "خروجی‌ها"
    override val studioExportText = "خروجی متن"
    override val studioExportImages = "خروجی تصاویر (ZIP)"
    override val studioCompressTitle = "فشرده‌سازی"
    override val studioCompressDpi = "دقت"
    override val studioCompressQuality = "کیفیت"
    override val studioCompressSave = "فشرده‌سازی و ذخیره"
    override val studioRedactTitle = "حذف واقعی محتوا"
    override val studioRedactHint = "روی صفحه بکشید تا ناحیهٔ حذف مشخص شود؛ محتوا در خروجی کاملاً پاک می‌شود."
    override val studioRedactClear = "پاک کردن نواحی"
    override val studioRedactSave = "حذف واقعی و ذخیره"
    override val studioFormsTitle = "پر کردن فرم"
    override val studioFormsEmpty = "این سند فرم قابل پر کردن ندارد"
    override val studioFormsFlatten = "مسطح‌سازی فرم"
    override val studioFormsSave = "ذخیرهٔ فرم"
    override val studioPasswordNeeded = "برای ویرایش این سند رمز لازم است"
    override val studioError = "انجام این کار ممکن نشد"
    override fun studioPageLabel(page: Int): String = "صفحهٔ ${num(page)}"
    override fun studioSelectedCount(count: Int): String = "${num(count)} صفحه انتخاب شده"
    override fun studioCompressDone(before: Long, after: Long): String =
        "از ${num((before / 1024).toInt())} به ${num((after / 1024).toInt())} کیلوبایت"
    override fun studioRedactDone(removed: Boolean): String =
        if (removed) "متن ناحیهٔ حذف‌شده پاک شد" else "ناحیه‌ای انتخاب نشده بود"
    override fun studioFormDone(filled: Int): String = "${num(filled)} فیلد ذخیره شد"
    override val backupTitle = "پشتیبان و بازیابی"
    override val backupCreate = "ساخت پشتیبان"
    override val backupIncludeDocs = "همراه با فایل سندها"
    override val backupEncryptToggle = "رمزگذاری"
    override val backupPassphrase = "گذرواژه (حداقل ۸ نویسه)"
    override val backupShare = "اشتراک فایل پشتیبان"
    override val backupFilesTitle = "پشتیبان‌های موجود"
    override val backupNoFiles = "هنوز پشتیبانی ساخته نشده است"
    override val backupPreviewTitle = "پیش‌نمایش پشتیبان"
    override val backupRestore = "بازیابی"
    override val backupRestoreReplace = "جایگزینی داده‌های فعلی"
    override val backupCreated = "پشتیبان ساخته و بررسی شد"
    override val backupRestored = "بازیابی انجام شد"
    override val backupEncryptedBadge = "رمزگذاری‌شده"
    override val backupError = "عملیات پشتیبان ناموفق بود"
    override val backupHistoryTitle = "تاریخچهٔ پشتیبان"
    override fun backupSummary(docs: Int, annotations: Int, notes: Int, cards: Int): String =
        "${num(docs)} سند · ${num(annotations)} حاشیه‌نویسی · ${num(notes)} یادداشت · ${num(cards)} کارت"
    override fun backupValid(valid: Boolean): String = if (valid) "بررسی سالم" else "بررسی ناموفق"
}

class EnStrings : PulpStrings {
    override val language = AppLanguage.EN
    override fun num(value: Int): String = value.toString()

    override val libraryTitle = "My Library"
    override val librarySubtitleOne = "book"
    override val librarySubtitleMany = "books"
    override fun librarySubtitle(count: Int, reading: Int): String =
        if (reading > 0) "$count ${if (count == 1) "book" else "books"} · $reading reading" else "$count ${if (count == 1) "book" else "books"}"

    override val searchPlaceholder = "Search your books…"
    override val clearSearch = "Clear search"
    override val continueReading = "Continue reading"
    override val startReading = "Start reading"
    override val continueAction = "Continue"
    override val filterAll = "All"
    override val filterReading = "Reading"
    override val filterFavorites = "Favourites"
    override val filterFinished = "Finished"
    override val sortLabel = "Sort"
    override val sortRecentRead = "Recently read"
    override val sortRecentAdded = "Recently added"
    override val sortTitle = "Title A–Z"
    override val sortProgress = "Most progress"
    override val viewGrid = "Shelf view"
    override val viewList = "List view"
    override val emptyTitle = "Your library is empty"
    override val emptyBody = "Add your first PDF and enjoy reading it."
    override val emptyAction = "Add a PDF"
    override val addDocument = "Add"
    override val importing = "Adding…"
    override val importUnsupportedTitle = "This file can't be opened"
    override val importFailed = "Couldn't add the file."
    override val openAction = "Open"
    override val deleteAction = "Delete"
    override val deletedToast = "Deleted"
    override val undoAction = "Undo"
    override val restoredToast = "Restored"
    override val favoriteAdd = "Add to favourites"
    override val favoriteRemove = "Remove from favourites"
    override val closeAction = "Close"
    override val switchLanguage = "Switch language"
    override val toggleAppearance = "Toggle appearance"
    override val pagesUnit = "pages"
    override fun pagesCount(count: Int): String = "$count ${if (count == 1) "page" else "pages"}"
    override fun readPercent(progress: Float): String = "${(progress * 100).toInt()}%"
    override val noResultsTitle = "Nothing found"
    override val noResultsBody = "Try a different search."
    override val formatBadgePdf = "PDF"
    override val libraryEmptyHint = "Add PDF files right from here"
    override val swipeFavoriteHint = "Favourite"
    override val swipeDeleteHint = "Delete"
    override fun formatLabel(info: FormatInfo): String = info.label

    override fun rejectionTitle(info: FormatInfo): String = when (info.rejection) {
        "empty" -> "The file is empty"
        "executable" -> "This is a program"
        "drm" -> "Protected file"
        "disk_image" -> "Disk image"
        "unknown" -> "Unknown file type"
        else -> importUnsupportedTitle
    }

    override fun rejectionBody(info: FormatInfo): String = when (info.rejection) {
        "empty" -> "This file has no content."
        "executable" -> "This is an executable program, not a document; Pulp never runs it."
        "drm" -> "This file is DRM-protected and Pulp does not remove DRM."
        "disk_image" -> "Disk images aren't supported."
        "unknown" -> "Pulp doesn't recognise this file type."
        "corrupt" -> "This file looks damaged or incomplete."
        "later_update" -> when (info.category) {
            FormatCategory.IMAGE -> "Images open directly in the next update."
            FormatCategory.REFLOWABLE -> "This book format opens directly in the next update."
            FormatCategory.SPREADSHEET -> "Spreadsheets open directly in the next update."
            FormatCategory.SLIDES -> "Presentations open directly in the next update."
            FormatCategory.TEXT, FormatCategory.CODE, FormatCategory.STRUCTURED -> "Text and code files open directly in the next update."
            FormatCategory.ARCHIVE, FormatCategory.COMIC -> "Archives open directly in the next update."
            FormatCategory.AUDIO, FormatCategory.VIDEO -> "Audio and video play in the next update."
            else -> "This format isn't supported in this build yet; it arrives in an upcoming update."
        }
        "unsupported" -> "This format isn't supported by Pulp yet."
        else -> "This file can't be opened."
    }

    override fun rejectionSuggestion(info: FormatInfo): String = when (info.rejection) {
        "empty", "executable", "drm" -> ""
        else -> "Convert it to PDF and add it again."
    }

    override val backAction = "Back"
    override val readerLoading = "Preparing the page…"
    override val bookmarkAction = "Bookmark"
    override val bookmarkAdded = "Bookmarked"
    override val bookmarkRemoved = "Bookmark removed"
    override val penAction = "Pen"
    override val penDone = "Done"
    override val paletteAction = "Palette"
    override val readingThemeTitle = "Background"
    override val themePaper = "Paper"
    override val themeSepia = "Sepia"
    override val themeNight = "Night"
    override val themeAmoled = "AMOLED"
    override val pageFilterTitle = "Page filter"
    override val filterNormal = "Normal"
    override val filterNightSoft = "Night soft"
    override val filterInvert = "Invert"
    override val filterGrayscale = "Grayscale"
    override val filterSepia = "Sepia"
    override val modePaged = "Paged"
    override val modeContinuous = "Scroll"
    override val inkColorsLabel = "Ink colour"
    override val strokeWidthLabel = "Thickness"
    override val undoActionShort = "Undo"
    override val redoActionShort = "Redo"
    override val pageIndicatorPrefix = "Page"
    override val ofWord = "of"
    override val prevPage = "Previous page"
    override val nextPage = "Next page"
    override val errorTitle = "Couldn't open this document"
    override val errorNotFound = "The file is no longer available."
    override val errorCorrupt = "The file is damaged or incomplete."
    override val errorTooLarge = "This file is too large for Pulp to open safely."
    override val errorOpenFailed = "The document could not be opened."
    override val errorStorage = "The file could not be stored."
    override val tryAgain = "Try again"
    override val backToLibrary = "Back to library"
    override val passwordTitle = "This PDF is password-protected"
    override val passwordHint = "Enter the password"
    override val passwordWrong = "That password isn't right. Try again."
    override val unlockAction = "Unlock"
    override val toggleChrome = "Show or hide the bars"
    override fun pageContentDescription(page: Int, total: Int): String = "Page $page of $total"
    override fun corruptAnnotationsSkipped(count: Int): String = "$count damaged annotation(s) were skipped"
    override val annotationsSaved = "Saved"
    override val readerProgressLabel = "Reading progress"
    override val recentSearchHint = "Search"
    override val madeBy = "Made by Pumpkin Labs"
    override val pageLabel = "Page"
    override val toolPen = "Pen"
    override val toolHighlighter = "Highlighter"
    override val toolEraser = "Eraser"
    override val toolShapes = "Shapes"
    override val toolText = "Note"
    override val toolSelect = "Select"
    override val penStyleBallpoint = "Ballpoint"
    override val penStyleFine = "Fine pen"
    override val penStylePencil = "Pencil"
    override val penStyleBrush = "Brush"
    override val penStyleMarker = "Marker"
    override val shapeLine = "Line"
    override val shapeArrow = "Arrow"
    override val shapeRect = "Rectangle"
    override val shapeRoundedRect = "Rounded rect"
    override val shapeEllipse = "Ellipse"
    override val shapeTriangle = "Triangle"
    override val zoomIn = "Zoom in"
    override val zoomOut = "Zoom out"
    override val zoomReset = "Reset zoom"
    override val zoomFitWidth = "Fit width"
    override val zoomFitPage = "Fit page"
    override val noteTitle = "Page note"
    override val noteHint = "Note text…"
    override val saveAction = "Save"
    override val cancelAction = "Cancel"
    override val annotationDeleted = "Annotation removed"
    override val selectionHint = "Drag to move"
    override fun zoomPercent(percent: Int): String = "$percent%"
    override val contentsAction = "Contents"
    override val outlineTitle = "Table of contents"
    override val thumbnailsTitle = "Pages"
    override val bookmarksTitle = "Bookmarks"
    override val moreActions = "More"
    override val pageJumpTitle = "Go to page"
    override val pageJumpHint = "Page number"
    override val goAction = "Go"
    override val shareAction = "Share"
    override val keepAwakeAction = "Keep screen on"
    override val dimAction = "Dim screen"
    override val orientationLockAction = "Lock rotation"
    override val rotateAction = "Rotate page"
    override val noOutline = "This book has no table of contents"
    override val noBookmarks = "No bookmarks yet"
    override val loadingOutline = "Reading contents…"
    override val outlineUntitled = "Untitled"

    override val reflowTypefaceTitle = "Typeface & size"
    override val reflowFontSerif = "Serif"
    override val reflowFontSans = "Sans"
    override val reflowFontMono = "Mono"
    override val reflowFontSmaller = "Smaller"
    override val reflowFontLarger = "Larger"
    override val reflowFontReset = "Default size"
    override val reflowChapterWord = "Chapter"
    override val reflowImageMissing = "Image unavailable"
    override fun reflowChapterOf(current: Int, total: Int): String = "Chapter $current of $total"
    override fun chaptersCount(count: Int): String = "$count ${if (count == 1) "chapter" else "chapters"}"
    override fun formatBadgeFor(mimeType: String?): String = formatBadge(mimeType)
    override fun sheetsCount(count: Int): String = "$count ${if (count == 1) "sheet" else "sheets"}"
    override fun slidesCount(count: Int): String = "$count ${if (count == 1) "slide" else "slides"}"
    override fun slideOf(current: Int, total: Int): String = "Slide $current of $total"
    override val emptySheet = "This sheet is empty"
    override val rowLabel = "Row"
    override val sheetLabel = "Sheet"
    override val slideWord = "Slide"

    override fun pageOf(current: Int, total: Int): String = "Page $current of $total"
    override fun filesCount(count: Int): String = "$count ${if (count == 1) "file" else "files"}"
    override val imageWord = "Image"
    override val archiveWord = "Archive"
    override val rtlReading = "Right-to-left reading"
    override val archiveEmpty = "This archive is empty"
    override val archiveOpenFailed = "This file inside the archive could not be opened"

    override val mediaWord = "Media"
    override val subtitleWord = "Subtitles"
    override val codeWord = "Code"
    override val playAction = "Play"
    override val pauseAction = "Pause"
    override val subtitlesAction = "Subtitles"
    override val jsonTreeAction = "Tree view"
    override val codeTextAction = "Text view"
    override val emptyCode = "This text file is empty"
    override fun cuesCount(count: Int): String = "$count ${if (count == 1) "cue" else "cues"}"
    override fun linesCount(count: Int): String = "$count ${if (count == 1) "line" else "lines"}"
    override fun clock(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
    }

    override val textResultsTitle = "In document text"
    override fun pageNumberLabel(page: Int): String = "Page $page"
    override val searchInDocument = "Search in document"
    override val searchDocPlaceholder = "Search text…"
    override val searchNoResults = "No matches"
    override val searchBusy = "Searching…"
    override val copyAction = "Copy"
    override val copiedToast = "Copied"
    override val linkTitle = "Link"

    override val studyTitle = "Study"
    override val studyCardsTab = "Cards"
    override val studyNotesTab = "Notes"
    override val studyStatsTab = "Stats"
    override val studyExportTab = "Export"
    override val studyReviewAction = "Review"
    override val studyAddCard = "New card"
    override val studyAddNote = "New note"
    override val studyRevealAction = "Show answer"
    override val studyRateAgain = "Again"
    override val studyRateHard = "Hard"
    override val studyRateGood = "Good"
    override val studyRateEasy = "Easy"
    override val studyCardFront = "Front"
    override val studyCardBack = "Back"
    override val studyNoteTitle = "Title"
    override val studyNoteBody = "Note text"
    override val studyExportMd = "Markdown export"
    override val studyExportCsv = "CSV export"
    override val studyExportHint = "Exports are written to the share folder; originals are never modified."
    override val studyNoCards = "No flashcards yet"
    override val studyNoNotes = "No notes yet"
    override val studyExportDone = "Export ready"
    override val studyExportEmpty = "Nothing to export yet"
    override val studyTotalLabel = "Total study time"
    override val studyTodayLabel = "Today"
    override val studyStreakLabel = "Day streak"
    override val studyActiveDaysLabel = "Active days"
    override val studyCardsLabel = "Cards"
    override fun studyDueLabel(count: Int): String = "$count due"
    override fun studyCardProgress(current: Int, total: Int): String = "Card $current of $total"
    override fun daysCount(days: Int): String = "$days ${if (days == 1) "day" else "days"}"
    override val studioTitle = "Studio"
    override val studioPagesTab = "Pages"
    override val studioDocTab = "Document"
    override val studioExportTab = "Export"
    override val studioRedactTab = "Redact"
    override val studioFormsTab = "Forms"
    override val studioRotateLeft = "Rotate left"
    override val studioRotateRight = "Rotate right"
    override val studioDelete = "Delete"
    override val studioDuplicate = "Duplicate"
    override val studioMoveEarlier = "Earlier"
    override val studioMoveLater = "Later"
    override val studioAddBlank = "Blank page"
    override val studioMergePdf = "Add PDF"
    override val studioAddImage = "Add image"
    override val studioExtract = "Extract"
    override val studioUndo = "Undo"
    override val studioReset = "Reset"
    override val studioSaveCopy = "Save copy"
    override val studioShare = "Share"
    override val studioSelectHint = "Select pages to edit"
    override val studioBlankPage = "Blank page"
    override val studioSaved = "New copy created"
    override val studioExporting = "Building export…"
    override val studioMetadataTitle = "Metadata"
    override val studioMetaTitleField = "Title"
    override val studioMetaAuthorField = "Author"
    override val studioMetaSubjectField = "Subject"
    override val studioMetaKeywordsField = "Keywords"
    override val studioMetaSave = "Save metadata"
    override val studioEncryptTitle = "Encryption"
    override val studioPasswordUser = "User password"
    override val studioPasswordOwner = "Owner password"
    override val studioEncryptSave = "Encrypt and save"
    override val studioFlattenTitle = "Flatten annotations"
    override val studioFlattenSave = "Flattened PDF"
    override val studioExportTitle = "Exports"
    override val studioExportText = "Text export"
    override val studioExportImages = "Images export (ZIP)"
    override val studioCompressTitle = "Compression"
    override val studioCompressDpi = "DPI"
    override val studioCompressQuality = "Quality"
    override val studioCompressSave = "Compress and save"
    override val studioRedactTitle = "True redaction"
    override val studioRedactHint = "Drag on the page to mark a redaction area; the content is fully removed in the export."
    override val studioRedactClear = "Clear areas"
    override val studioRedactSave = "Redact and save"
    override val studioFormsTitle = "Fill form"
    override val studioFormsEmpty = "This document has no fillable form"
    override val studioFormsFlatten = "Flatten form"
    override val studioFormsSave = "Save form"
    override val studioPasswordNeeded = "This document needs its password to be edited"
    override val studioError = "That action could not be completed"
    override fun studioPageLabel(page: Int): String = "Page $page"
    override fun studioSelectedCount(count: Int): String = "$count selected"
    override fun studioCompressDone(before: Long, after: Long): String =
        "${before / 1024} KB to ${after / 1024} KB"
    override fun studioRedactDone(removed: Boolean): String =
        if (removed) "Redacted text is gone" else "No area was marked"
    override fun studioFormDone(filled: Int): String = "$filled fields saved"
    override val backupTitle = "Backup & restore"
    override val backupCreate = "Create backup"
    override val backupIncludeDocs = "Include document files"
    override val backupEncryptToggle = "Encrypt"
    override val backupPassphrase = "Passphrase (at least 8 characters)"
    override val backupShare = "Share backup file"
    override val backupFilesTitle = "Available backups"
    override val backupNoFiles = "No backups yet"
    override val backupPreviewTitle = "Backup preview"
    override val backupRestore = "Restore"
    override val backupRestoreReplace = "Replace current data"
    override val backupCreated = "Backup created and verified"
    override val backupRestored = "Restore completed"
    override val backupEncryptedBadge = "Encrypted"
    override val backupError = "The backup action failed"
    override val backupHistoryTitle = "Backup history"
    override fun backupSummary(docs: Int, annotations: Int, notes: Int, cards: Int): String =
        "$docs documents · $annotations annotations · $notes notes · $cards cards"
    override fun backupValid(valid: Boolean): String = if (valid) "Verified" else "Verification failed"
}

val LocalPulpStrings = compositionLocalOf<PulpStrings> { FaStrings() }

fun stringsFor(language: AppLanguage): PulpStrings = when (language) {
    AppLanguage.FA -> FaStrings()
    AppLanguage.EN -> EnStrings()
}
