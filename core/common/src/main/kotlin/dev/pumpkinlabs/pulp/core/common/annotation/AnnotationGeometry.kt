package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure geometry for annotations in PDF page space (origin top-left, units = PDF points).
 * Every operation is deterministic and covered by JVM unit tests.
 */
object AnnotationGeometry {

    fun isBoxed(type: AnnotationType): Boolean = when (type) {
        AnnotationType.RECTANGLE,
        AnnotationType.ROUNDED_RECTANGLE,
        AnnotationType.CIRCLE,
        AnnotationType.ELLIPSE,
        AnnotationType.TRIANGLE,
        AnnotationType.STICKY_NOTE,
        AnnotationType.TEXT_BOX,
        AnnotationType.IMAGE,
        AnnotationType.SIGNATURE,
        AnnotationType.STAMP,
        -> true
        else -> false
    }

    /** Unrotated, axis-aligned bounding box of the defining geometry. */
    fun bounds(a: Annotation): PageBox {
        if (a.type == AnnotationType.HIGHLIGHT_TEXT && a.rects.isNotEmpty()) {
            return unionBoxes(a.rects)
        }
        if (a.points.isEmpty()) {
            return PageBox(0f, 0f, 1f, 1f)
        }
        val lineWidth = if (a.type == AnnotationType.LINE || a.type == AnnotationType.ARROW) {
            0f
        } else {
            max(0f, a.style.widthPt * 0.5f)
        }
        val b = PageBox.fromPoints(a.points)
        return PageBox(b.left - lineWidth, b.top - lineWidth, b.right + lineWidth, b.bottom + lineWidth)
    }

    /** Axis-aligned bounds that include [Annotation.rotationDeg]. */
    fun visualBounds(a: Annotation): PageBox {
        val b = bounds(a)
        if (a.rotationDeg.mod(360f) == 0f) return b
        val corners = cornersOf(b).map { rotateAround(it.first, it.second, b.centerX, b.centerY, a.rotationDeg) }
        return PageBox(
            corners.minOf { it.first },
            corners.minOf { it.second },
            corners.maxOf { it.first },
            corners.maxOf { it.second },
        )
    }

    fun cornersOf(box: PageBox): List<Pair<Float, Float>> = listOf(
        box.left to box.top,
        box.right to box.top,
        box.right to box.bottom,
        box.left to box.bottom,
    )

    fun unionBoxes(boxes: List<PageBox>): PageBox {
        require(boxes.isNotEmpty())
        return PageBox(
            boxes.minOf { it.left },
            boxes.minOf { it.top },
            boxes.maxOf { it.right },
            boxes.maxOf { it.bottom },
        )
    }

    fun unionBounds(annotations: List<Annotation>): PageBox? {
        if (annotations.isEmpty()) return null
        return unionBoxes(annotations.map { visualBounds(it) })
    }

    fun rotateAround(x: Float, y: Float, cx: Float, cy: Float, degrees: Float): Pair<Float, Float> {
        val rad = Math.toRadians(degrees.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = x - cx
        val dy = y - cy
        return (cx + dx * c - dy * s) to (cy + dx * s + dy * c)
    }

    /**
     * Clamps a translation delta so the visual bounds do not move further beyond the page edge.
     * Existing half-stroke overflow at a page edge is preserved instead of causing an inward jump,
     * and an annotation that already fills the page cannot crash or explode.
     */
    fun clampTranslationDelta(vb: PageBox, pageWidthPt: Float, pageHeightPt: Float, dx: Float, dy: Float): Pair<Float, Float> {
        val minDx = minOf(0f, -vb.left)
        val maxDx = maxOf(0f, pageWidthPt - vb.right)
        val minDy = minOf(0f, -vb.top)
        val maxDy = maxOf(0f, pageHeightPt - vb.bottom)
        return dx.coerceIn(minDx, maxDx) to dy.coerceIn(minDy, maxDy)
    }

    /**
     * Translate an annotation and clamp it so its visual bounds stay on the page.
     * Locked annotations are returned unchanged.
     */
    fun translate(a: Annotation, dx: Float, dy: Float): Annotation {
        if (a.locked) return a
        val vb = visualBounds(a)
        val (clampedDx, clampedDy) = clampTranslationDelta(vb, a.pageWidthPt, a.pageHeightPt, dx, dy)
        return translateUnclamped(a, clampedDx, clampedDy)
    }

    /** Exact translation without page clamping (used for groups after a shared clamp). */
    fun translateUnclamped(a: Annotation, dx: Float, dy: Float): Annotation {
        if (dx == 0f && dy == 0f) return a
        return a.copy(
            points = a.points.map { it.copy(x = it.x + dx, y = it.y + dy) },
            rects = a.rects.map { it.copy(left = it.left + dx, right = it.right + dx, top = it.top + dy, bottom = it.bottom + dy) },
        )
    }

    /**
     * Translates a group together with one shared clamp so relative spacing never collapses when
     * the selection touches a page edge. Locked annotations stay fixed.
     */
    fun translateGroup(annotations: List<Annotation>, dx: Float, dy: Float, pageWidthPt: Float, pageHeightPt: Float): List<Annotation> {
        val movable = annotations.filter { !it.locked }
        if (movable.isEmpty()) return annotations
        val union = unionBounds(movable) ?: return annotations
        val (cdx, cdy) = clampTranslationDelta(union, pageWidthPt, pageHeightPt, dx, dy)
        return annotations.map { if (it.locked) it else translateUnclamped(it, cdx, cdy) }
    }

    /** Moves an annotation to an absolute center position. */
    fun moveCenterTo(a: Annotation, cx: Float, cy: Float): Annotation {
        val b = visualBounds(a)
        return translate(a, cx - b.centerX, cy - b.centerY)
    }

    /**
     * Resize an annotation so its unrotated geometry maps [oldBounds] -> [newBounds].
     * Rotation is preserved. If [keepAspect] is true, aspect ratio of the old bounds is kept.
     */
    fun resize(a: Annotation, oldBounds: PageBox, proposed: PageBox, keepAspect: Boolean = false): Annotation {
        if (a.locked) return a
        var target = PageBox(
            left = min(proposed.left, proposed.right),
            top = min(proposed.top, proposed.bottom),
            right = max(proposed.left, proposed.right),
            bottom = max(proposed.top, proposed.bottom),
        )
        // Minimum interactive size.
        val minSize = 4f
        if (target.width < minSize) target = target.copy(right = target.left + minSize)
        if (target.height < minSize) target = target.copy(bottom = target.top + minSize)

        var tl = target.left
        var tt = target.top
        var rr = target.right
        var bb = target.bottom

        val oldW = max(oldBounds.width, 0.001f)
        val oldH = max(oldBounds.height, 0.001f)

        if (keepAspect) {
            val aspect = oldW / oldH
            val newW = rr - tl
            val newH = bb - tt
            if (newW / newH > aspect) {
                val adjustedW = newH * aspect
                rr = tl + adjustedW
            } else {
                val adjustedH = newW / aspect
                bb = tt + adjustedH
            }
        }

        val sx = (rr - tl) / oldW
        val sy = (bb - tt) / oldH

        fun mapPoint(x: Float, y: Float): Pair<Float, Float> =
            (tl + (x - oldBounds.left) * sx) to (tt + (y - oldBounds.top) * sy)

        if (a.type == AnnotationType.HIGHLIGHT_TEXT && a.rects.isNotEmpty()) {
            val newRects = a.rects.map { r ->
                val p1 = mapPoint(r.left, r.top)
                val p2 = mapPoint(r.right, r.bottom)
                PageBox(p1.first, p1.second, p2.first, p2.second)
            }
            return a.copy(rects = newRects, points = emptyList())
        }

        if (a.points.isEmpty()) return a
        val newPoints = a.points.map { p ->
            val (nx, ny) = mapPoint(p.x, p.y)
            p.copy(x = nx, y = ny)
        }
        return a.copy(points = newPoints)
    }

    /** Pivot for a rotation in annotation page space (unrotated bounds center). */
    fun rotationPivot(a: Annotation): Pair<Float, Float> {
        val b = bounds(a)
        return b.centerX to b.centerY
    }

    /** Rotate an annotation by [deltaDeg] degrees around its bounding-box center. */
    fun rotate(a: Annotation, deltaDeg: Float): Annotation = rotateAround(a, deltaDeg, null)

    /**
     * Rotate an annotation by [deltaDeg] degrees around [pivot]. Boxed objects and text highlights
     * store the rotation angle; freehand/line objects rotate their points. Passing the same pivot
     * captured at gesture start makes incremental drags drift-free and exact for repeated turns.
     */
    fun rotateAround(a: Annotation, deltaDeg: Float, pivot: Pair<Float, Float>?): Annotation {
        if (a.locked) return a
        if (isBoxed(a.type) || a.type == AnnotationType.HIGHLIGHT_TEXT) {
            return a.copy(rotationDeg = normalizeDegrees(a.rotationDeg + deltaDeg))
        }
        val (cx, cy) = pivot ?: rotationPivot(a)
        return a.copy(
            points = a.points.map { p ->
                val (nx, ny) = rotateAround(p.x, p.y, cx, cy, deltaDeg)
                p.copy(x = nx, y = ny)
            },
            rects = a.rects.map { r ->
                val a1 = rotateAround(r.left, r.top, cx, cy, deltaDeg)
                val b1 = rotateAround(r.right, r.bottom, cx, cy, deltaDeg)
                val a2 = rotateAround(r.left, r.bottom, cx, cy, deltaDeg)
                val b2 = rotateAround(r.right, r.top, cx, cy, deltaDeg)
                PageBox(
                    minOf(a1.first, b1.first, a2.first, b2.first),
                    minOf(a1.second, b1.second, a2.second, b2.second),
                    maxOf(a1.first, b1.first, a2.first, b2.first),
                    maxOf(a1.second, b1.second, a2.second, b2.second),
                )
            },
        )
    }

    fun normalizeDegrees(deg: Float): Float {
        var d = deg % 360f
        if (d < 0f) d += 360f
        return d
    }

    /** Hit test with tolerance in PDF points. Boxed objects are tested with rotation applied. */
    fun hitTest(a: Annotation, x: Float, y: Float, tolerance: Float = 4f): Boolean {
        val closedShape = a.type == AnnotationType.INK && a.style.brush == BrushKind.SHAPE
        val extra = tolerance + if (a.type in setOf(AnnotationType.INK, AnnotationType.HIGHLIGHT_FREEFORM, AnnotationType.SPRAY)) {
            a.style.widthPt * 0.5f
        } else {
            0f
        }
        return when (a.type) {
            AnnotationType.HIGHLIGHT_TEXT -> {
                val b = bounds(a)
                val (ux, uy) = if (a.rotationDeg.mod(360f) == 0f) {
                    x to y
                } else {
                    rotateAround(x, y, b.centerX, b.centerY, -a.rotationDeg)
                }
                a.rects.any { it.contains(ux, uy, tolerance) }
            }
            AnnotationType.INK, AnnotationType.HIGHLIGHT_FREEFORM, AnnotationType.SPRAY -> {
                if (a.points.size == 1) {
                    hypot(x - a.points[0].x, y - a.points[0].y) <= extra
                } else {
                    val poly = a.points.map { it.x to it.y }
                    val edgeHit = (0 until a.points.size - 1).any { i ->
                        distanceToSegment(x, y, a.points[i].x, a.points[i].y, a.points[i + 1].x, a.points[i + 1].y) <= extra
                    } || (closedShape && a.points.size >= 3 && distanceToSegment(
                        x, y, a.points.last().x, a.points.last().y, a.points.first().x, a.points.first().y,
                    ) <= extra)
                    edgeHit || (closedShape && a.points.size >= 3 && pointInPolygon(x, y, poly))
                }
            }
            AnnotationType.LINE, AnnotationType.ARROW -> {
                if (a.points.size < 2) false
                else distanceToSegment(x, y, a.points.first().x, a.points.first().y, a.points.last().x, a.points.last().y) <= extra + 2f
            }
            else -> {
                if (isBoxed(a.type)) {
                    val b = bounds(a)
                    val (ux, uy) = if (a.rotationDeg.mod(360f) == 0f) {
                        x to y
                    } else {
                        rotateAround(x, y, b.centerX, b.centerY, -a.rotationDeg)
                    }
                    b.contains(ux, uy, tolerance)
                } else {
                    a.points.any { hypot(x - it.x, y - it.y) <= extra }
                }
            }
        }
    }

    fun distanceToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    /** Select annotations whose visual bounds intersect a lasso polygon (page points). */
    fun lassoSelect(annotations: List<Annotation>, lasso: List<Pair<Float, Float>>): List<Annotation> {
        if (lasso.size < 3) return emptyList()
        val lassoBox = PageBox(
            lasso.minOf { it.first }, lasso.minOf { it.second },
            lasso.maxOf { it.first }, lasso.maxOf { it.second },
        )
        return annotations.filter { a ->
            val b = visualBounds(a)
            if (b.right < lassoBox.left || b.left > lassoBox.right || b.bottom < lassoBox.top || b.top > lassoBox.bottom) {
                return@filter false
            }
            // An annotation is selected when its center is inside the lasso, any corner is inside,
            // or the lasso lies completely inside the annotation (quick enclosure).
            val centerInside = pointInPolygon(b.centerX, b.centerY, lasso)
            val cornerInside = cornersOf(b).any { pointInPolygon(it.first, it.second, lasso) }
            val lassoInside = lasso.all { pointInPolygon(it.first, it.second, cornersOf(b)) }
            centerInside || cornerInside || lassoInside
        }
    }

    fun rectSelect(annotations: List<Annotation>, selection: PageBox): List<Annotation> {
        val s = selection.normalized()
        return annotations.filter { a ->
            val b = visualBounds(a)
            b.left <= s.right && b.right >= s.left && b.top <= s.bottom && b.bottom >= s.top
        }
    }

    fun pointInPolygon(x: Float, y: Float, poly: List<Pair<Float, Float>>): Boolean {
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val xi = poly[i].first
            val yi = poly[i].second
            val xj = poly[j].first
            val yj = poly[j].second
            val intersects = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { abs(it) > 1e-9f } ?: 1e-9f) + xi)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * Pixel-style geometric eraser: removes points within [radius] of (x, y) and splits a freehand
     * stroke into contiguous surviving fragments. Extra fragments receive deterministic IDs.
     * For non-stroke objects the object is removed when hit.
     */
    fun erasePixel(a: Annotation, x: Float, y: Float, radius: Float): List<Annotation> {
        if (a.locked) return listOf(a)
        val erasable = a.type in setOf(
            AnnotationType.INK, AnnotationType.HIGHLIGHT_FREEFORM, AnnotationType.SPRAY,
        )
        if (!erasable) {
            return if (hitTest(a, x, y, tolerance = radius)) emptyList() else listOf(a)
        }
        val keep = a.points.map { hypot(it.x - x, it.y - y) > radius }
        if (keep.all { it }) return listOf(a)
        if (keep.none { it }) return emptyList()
        val fragments = mutableListOf<MutableList<StrokePoint>>()
        var current = mutableListOf<StrokePoint>()
        for (i in a.points.indices) {
            if (keep[i]) {
                current.add(a.points[i])
            } else if (current.size >= 2) {
                fragments.add(current)
                current = mutableListOf()
            } else {
                current = mutableListOf()
            }
        }
        if (current.size >= 2) fragments.add(current)
        if (fragments.isEmpty()) {
            // Retain tiny surviving dots so the eraser never silently deletes unrelated work.
            val survivors = a.points.filterIndexed { i, _ -> keep[i] }
            if (survivors.isEmpty()) return emptyList()
            return listOf(a.copy(points = survivors))
        }
        return fragments.mapIndexed { index, pts ->
            if (index == 0) a.copy(points = pts.toList())
            else a.copy(id = "${a.id}#f$index", points = pts.toList())
        }
    }

    /** Creates a duplicate with a new id and an optional z-index. */
    fun duplicate(a: Annotation, newId: String, zIndex: Int = a.zIndex): Annotation =
        a.copy(id = newId, zIndex = zIndex, groupId = null, locked = false)

    /** True if two annotations overlap enough to be considered intersecting. */
    fun intersects(a: Annotation, b: Annotation): Boolean {
        val ab = visualBounds(a)
        val bb = visualBounds(b)
        return ab.left <= bb.right && ab.right >= bb.left && ab.top <= bb.bottom && ab.bottom >= bb.top
    }
}
