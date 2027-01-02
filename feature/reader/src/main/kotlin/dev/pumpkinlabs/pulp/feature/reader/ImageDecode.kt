package dev.pumpkinlabs.pulp.feature.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer

/** Decodes a still image sampled to at least [reqWidth] × [reqHeight]; null when undecodable. */
internal fun decodeBitmapSampled(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= reqWidth && bounds.outHeight / (sample * 2) >= reqHeight) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
}

/** Pixel size of an encoded image without decoding its pixels, or null when undecodable. */
internal fun imagePixelSize(bytes: ByteArray): Pair<Int, Int>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth to bounds.outHeight else null
}

/**
 * Decodes an animated GIF or WebP into a platform [AnimatedImageDrawable] on API 28+.
 * Still images and undecodable bytes return null so callers fall back to the bitmap path.
 */
@RequiresApi(Build.VERSION_CODES.P)
internal fun decodeAnimatedOrNull(bytes: ByteArray): AnimatedImageDrawable? {
    val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
    val drawable: Drawable = runCatching { ImageDecoder.decodeDrawable(source) }.getOrNull() ?: return null
    return drawable as? AnimatedImageDrawable
}
