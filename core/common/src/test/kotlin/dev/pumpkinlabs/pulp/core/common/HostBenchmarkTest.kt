package dev.pumpkinlabs.pulp.core.common

import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDocument
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraft
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraftCodec
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationPayloadCodec
import dev.pumpkinlabs.pulp.core.common.annotation.ToolSessionReducer
import dev.pumpkinlabs.pulp.core.common.annotation.ToolSessionState
import dev.pumpkinlabs.pulp.core.common.backup.BackupCrypto
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.PageSizePt
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import dev.pumpkinlabs.pulp.core.common.model.Tool
import dev.pumpkinlabs.pulp.core.common.pdf.ImagePdfPage
import dev.pumpkinlabs.pulp.core.common.pdf.MinimalPdfWriter
import dev.pumpkinlabs.pulp.core.common.reader.LodDirectory
import dev.pumpkinlabs.pulp.core.common.reader.PageRenderConfig
import dev.pumpkinlabs.pulp.core.common.reader.PageRenderPlanner
import dev.pumpkinlabs.pulp.core.common.reader.PixelSize
import dev.pumpkinlabs.pulp.core.common.reader.RenderKeys
import dev.pumpkinlabs.pulp.core.common.reader.RenderTier
import dev.pumpkinlabs.pulp.core.common.reader.ReaderLayoutEngine
import dev.pumpkinlabs.pulp.core.common.reader.ViewportMath
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * Host-side microbenchmarks for pure JVM components. These are NOT Android device benchmarks;
 * they guard algorithmic regressions and are reported separately in BENCHMARKS.md.
 */
class HostBenchmarkTest {

    private fun bench(name: String, budgetMs: Double, block: () -> Unit): Pair<String, Double> {
        // Warm-up then measure best of 3 to reduce JIT noise on shared CI runners.
        block()
        var best = Double.MAX_VALUE
        repeat(3) {
            val start = System.nanoTime()
            block()
            val ms = (System.nanoTime() - start) / 1_000_000.0
            if (ms < best) best = ms
        }
        assertTrue("$name took ${"%.2f".format(Locale.US, best)} ms, budget $budgetMs ms", best <= budgetMs)
        return name to best
    }

    @Test
    fun hostMicrobenchmarksStayWithinRegressionBudgets() {
        val rows = ArrayList<Pair<String, Double>>()
        val stroke = Annotation(
            id = "bench", documentId = "doc", pageIndex = 0, type = AnnotationType.INK,
            points = List(10_000) { StrokePoint(it * 0.05f, (it % 700) * 0.5f, 0.5f + (it % 50) / 100f, 0f, it.toLong()) },
        )
        rows.add(bench("Encode 10,000-point annotation payload", 150.0) { AnnotationPayloadCodec.encode(stroke) })
        val encoded = AnnotationPayloadCodec.encode(stroke)
        rows.add(bench("Decode 10,000-point annotation payload", 150.0) { AnnotationPayloadCodec.decode(encoded) })

        val draft = AnnotationDraft("doc", 1L, List(50) { stroke.copy(id = "a$it") })
        rows.add(bench("Encode 50 x 10,000-point crash draft (500k points)", 1500.0) { AnnotationDraftCodec.encode(draft) })
        val draftBytes = AnnotationDraftCodec.encode(draft)
        rows.add(bench("Decode 50 x 10,000-point crash draft", 1500.0) { AnnotationDraftCodec.decode(draftBytes) })

        rows.add(bench("Apply 2,000 add/undo/redo commands", 600.0) {
            val document = AnnotationDocument()
            val small = stroke.copy(points = stroke.points.take(20))
            repeat(1000) { i ->
                document.add(listOf(small.copy(id = "c$i")))
                if (i % 2 == 0) document.undo() else document.redo()
            }
        })

        val sizes = List(1000) { if (it % 7 == 0) PageSizePt(842f, 595f) else PageSizePt(595f, 842f) }
        rows.add(bench("Layout 1,000 mixed pages x 20 (continuous, fit width, zoom 2)", 1500.0) {
            repeat(20) {
                ReaderLayoutEngine.layout(sizes, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 2f, padding = 48f, gap = 32f)
            }
        })
        rows.add(bench("Two-page RTL layout 1,000 pages x 20", 1500.0) {
            repeat(20) {
                ReaderLayoutEngine.layout(sizes, 1600f, 1000f, ReaderLayoutMode.TWO_PAGE, FitMode.PAGE, 1f, rotationSteps = 1, rtl = true, padding = 48f, gap = 32f)
            }
        })

        rows.add(bench("LOD plan + resolve + record 10,000 zoom frames", 300.0) {
            val config = PageRenderConfig()
            val dir = LodDirectory()
            val preview = PageRenderPlanner.previewSize(595f, 842f, config)
            dir.record(LodDirectory.Entry(RenderKeys.preview(1, 0, preview), 0, preview.width, preview.height, RenderTier.PREVIEW))
            repeat(10_000) { i ->
                val target = PageRenderPlanner.detailTarget(700f + (i % 60) * 30f, 1000f + (i % 60) * 40f, 595f, 842f, 2_000_000, config)
                val res = dir.resolve(0, target.size.width, target.size.height)
                if (i % 25 == 0 && res.entry?.tier == RenderTier.FULL) {
                    dir.remove(res.entry!!.key)
                }
            }
        })
        rows.add(bench("Viewport anchor zoom on 1,000-page layout x 60", 800.0) {
            val layout = ReaderLayoutEngine.layout(sizes, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 1f, padding = 48f, gap = 32f)
            repeat(60) { i ->
                val z = 1f + (i % 40) * 0.15f
                ViewportMath.zoomAnchored(
                    layout, 0f, layout.slots[10].rect.top, z, 540f, 960f, sizes,
                    ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 0, false, 48f, 32f,
                )
            }
        })
        rows.add(bench("Visible-page lookup on 1,000-page layout x 2,000", 200.0) {
            val layout = ReaderLayoutEngine.layout(sizes, 1080f, 1920f, ReaderLayoutMode.CONTINUOUS, FitMode.WIDTH, 2f, padding = 48f, gap = 32f)
            repeat(2_000) { i ->
                val slot = layout.slots[i % layout.slots.size]
                ReaderLayoutEngine.visiblePages(layout, 0f, slot.rect.top, 0f)
            }
        })
        val prefs = ReaderPreferences()
        rows.add(bench("Tool session switching + size edits x 10,000", 300.0) {
            var s = ToolSessionState()
            val tools = listOf(Tool.BALLPOINT, Tool.BRUSH, Tool.HIGHLIGHTER, Tool.ERASER_STROKE, Tool.RECTANGLE)
            repeat(10_000) { i ->
                s = ToolSessionReducer.selectTool(s, tools[i % tools.size], prefs)
                s = ToolSessionReducer.updateActiveStyle(s, { it.copy(widthPt = 1f + (i % 20)) }, prefs)
                if (i % 10 == 0) s = ToolSessionReducer.setReadingMode(s)
                if (i % 11 == 0) s = ToolSessionReducer.enterDrawingMode(s, prefs)
            }
        })

        val jpeg = ByteArray(12_000) { (it * 17 + 3).toByte() }
        val pages = List(50) { ImagePdfPage(jpeg, 64, 96, 595f, 842f) }
        rows.add(bench("MinimalPdfWriter 50 image pages", 400.0) { MinimalPdfWriter.writeImagePdf(pages, "Benchmark", "Pulp") })

        val payload = ByteArray(2 * 1024 * 1024) { it.toByte() }
        rows.add(bench("BackupCrypto streaming AES-256-GCM 2 MB (PBKDF2 210k)", 3500.0) {
            val out = ByteArrayOutputStream()
            BackupCrypto.encryptStreaming(payload.inputStream(), out, "benchmark-passphrase".toCharArray())
        })

        val reportDir = File("build/reports")
        reportDir.mkdirs()
        val report = buildString {
            appendLine("# Pulp host microbenchmarks (JVM) — generated by HostBenchmarkTest")
            appendLine("# Environment: ${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}, ${Runtime.getRuntime().availableProcessors()} CPUs")
            appendLine("# Mode: best of 3 runs after one warm-up. Host JVM only; not an Android device benchmark.")
            for ((name, ms) in rows) appendLine("%s\t%.3f ms".format(Locale.US, name, ms))
        }
        File(reportDir, "pulp-host-benchmark.txt").writeText(report)
    }
}
