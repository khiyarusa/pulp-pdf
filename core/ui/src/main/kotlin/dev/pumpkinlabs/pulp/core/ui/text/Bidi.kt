package dev.pumpkinlabs.pulp.core.ui.text

import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * Picks the base direction of a passage from its first strong character so an English
 * paragraph keeps its punctuation in place while the interface itself is right-to-left.
 * Passages without a strong character fall back to [fallback].
 */
fun contentDirection(text: String, fallback: LayoutDirection): LayoutDirection {
    for (ch in text) {
        val direction = Character.getDirectionality(ch).toInt()
        if (direction == Character.DIRECTIONALITY_LEFT_TO_RIGHT.toInt()) return LayoutDirection.Ltr
        if (direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT.toInt() ||
            direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC.toInt()
        ) {
            return LayoutDirection.Rtl
        }
    }
    return fallback
}

/** Compose text direction matching this layout direction. */
fun LayoutDirection.asTextDirection(): TextDirection =
    if (this == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr
