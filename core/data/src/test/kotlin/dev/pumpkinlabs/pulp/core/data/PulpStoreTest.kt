package dev.pumpkinlabs.pulp.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PulpStoreTest {
    @Test
    fun titleFromFileNameShouldCleanCommonPatterns() {
        assertEquals("The Art of Reading", PulpStore.titleFromFileName("The Art of Reading.pdf"))
        assertEquals("Pulp Design Systems", PulpStore.titleFromFileName("/storage/emulated/0/Download/Pulp_Design_Systems.PDF"))
        assertEquals("مبانی مطالعه", PulpStore.titleFromFileName("مبانی مطالعه.pdf"))
        assertEquals("notes", PulpStore.titleFromFileName("notes"))
        assertEquals("Untitled", PulpStore.titleFromFileName(".pdf"))
        assertEquals("a b", PulpStore.titleFromFileName("a   b.pdf"))
    }

    @Test
    fun titleFromFileNameShouldCapLength() {
        val longName = "x".repeat(400) + ".pdf"
        assertEquals(180, PulpStore.titleFromFileName(longName).length)
    }
}
