package dev.pumpkinlabs.pulp.core.ui

import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.ui.i18n.stringsFor
import dev.pumpkinlabs.pulp.core.rust.FormatCategory
import dev.pumpkinlabs.pulp.core.rust.FormatInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringsTest {
    @Test
    fun persianShouldUsePersianDigitsAndRtl() {
        val fa = stringsFor(AppLanguage.FA)
        assertTrue(fa.isRtl)
        assertEquals("۱۲ کتاب · ۱ در حال خواندن", fa.librarySubtitle(12, 1))
        assertEquals("۴۲٪", fa.readPercent(0.42f))
        assertEquals("صفحهٔ ۳ از ۱۲", "${fa.pageIndicatorPrefix} ${fa.num(3)} ${fa.ofWord} ${fa.num(12)}")
    }

    @Test
    fun englishShouldUseLatinDigitsAndLtr() {
        val en = stringsFor(AppLanguage.EN)
        assertEquals(false, en.isRtl)
        assertEquals("1 book", en.librarySubtitle(1, 0))
        assertEquals("2 books · 1 reading", en.librarySubtitle(2, 1))
        assertEquals("42%", en.readPercent(0.42f))
        assertEquals("Page 3 of 12", "${en.pageIndicatorPrefix} ${en.num(3)} ${en.ofWord} ${en.num(12)}")
    }

    @Test
    fun rejectionMessagesShouldBeHumanForEveryCode() {
        for (language in AppLanguage.entries) {
            val strings = stringsFor(language)
            for (code in listOf("empty", "executable", "drm", "disk_image", "unknown", "later_update", "unsupported", "corrupt")) {
                val info = FormatInfo(
                    id = "x", label = "X file", extension = "x",
                    category = FormatCategory.REFLOWABLE, modes = emptyList(), availableNow = false,
                    rejection = code, reason = "r", suggestion = "s",
                )
                assertTrue(strings.rejectionTitle(info).isNotBlank())
                assertTrue(strings.rejectionBody(info).isNotBlank())
            }
        }
    }

    @Test
    fun zoomPercentShouldBeLocalised() {
        assertEquals("۱۴۰٪", stringsFor(AppLanguage.FA).zoomPercent(140))
        assertEquals("100%", stringsFor(AppLanguage.EN).zoomPercent(100))
        assertEquals("قلم", stringsFor(AppLanguage.FA).toolPen)
        assertEquals("Highlighter", stringsFor(AppLanguage.EN).toolHighlighter)
    }

    @Test
    fun preferenceEnumsShouldParseKeysAndFallBackSafely() {
        assertEquals(PageFilterName.NIGHT_SOFT, PageFilterName.fromKey("NIGHT"))
        assertEquals(PageFilterName.NORMAL, PageFilterName.fromKey("bogus"))
        assertEquals(PageFilterName.NORMAL, PageFilterName.fromKey(null))
        assertEquals(ReaderThemeName.AMOLED, ReaderThemeName.fromKey("AMOLED"))
        assertEquals(ReaderThemeName.PAPER, ReaderThemeName.fromKey("BLACK"))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.FA, AppLanguage.fromTag("fa"))
    }
}
