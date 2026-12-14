package com.boringdroid.systemui.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache

/**
 * 把状态图标里的深色笔画改成目标色，保留电池绿色、通知红点这类高饱和颜色。
 * 浅色笔画（例如充电闪电）不动，避免在浅色顶栏上被涂黑。
 */
object TopBarContrastIcons {
    private val cache = LruCache<Long, Bitmap>(48)

    fun recolorDarkGlyphs(context: Context, resId: Int, tint: Int): Drawable {
        val key = (resId.toLong() shl 32) xor (tint.toLong() and 0xffffffffL)
        val cached = cache.get(key)
        val bitmap = cached ?: render(context, resId, tint).also { cache.put(key, it) }
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun render(context: Context, resId: Int, tint: Int): Bitmap {
        val drawable = context.getDrawable(resId)
            ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val source = drawableToBitmap(drawable)
        val bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        bitmap.density = source.density
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return bitmap
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val tr = Color.red(tint)
        val tg = Color.green(tint)
        val tb = Color.blue(tint)
        val tintAlpha = Color.alpha(tint)
        val grayInk = isOpaqueGrayArtwork(pixels)
        for (i in pixels.indices) {
            val color = pixels[i]
            val alpha = color ushr 24
            if (alpha == 0) continue
            val r = (color shr 16) and 0xff
            val g = (color shr 8) and 0xff
            val b = color and 0xff
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val saturation = if (max == 0) 0f else (max - min).toFloat() / max
            // 只改黑、灰、白笔画。绿色电量、红色通知点、青色标记的饱和度更高，留着。
            if (saturation < 0.22f) {
                val coverage = if (grayInk) grayInkCoverage(alpha, r, g, b) else alpha
                val outAlpha = coverage * tintAlpha / 255
                pixels[i] = (outAlpha shl 24) or (tr shl 16) or (tg shl 8) or tb
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    /**
     * 音量顶栏图把笔画画成不透明的 #545454，旁边的搜索、Wi-Fi 则是近黑加透明度。
     * 这种图要先折成同样的墨量，否则会比其它图标灰一档，或者在浅色笔画下变成一块实心白。
     */
    private fun isOpaqueGrayArtwork(pixels: IntArray): Boolean {
        var gray = 0
        var black = 0
        for (color in pixels) {
            val alpha = color ushr 24
            if (alpha < 200) continue
            val r = (color shr 16) and 0xff
            val g = (color shr 8) and 0xff
            val b = color and 0xff
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            if (max != 0 && (max - min).toFloat() / max >= 0.22f) continue
            val lum = (r + g + b) / 3
            if (lum < 48) black++ else if (lum < 180) gray++
        }
        return gray > black && gray > 30
    }

    private fun grayInkCoverage(alpha: Int, r: Int, g: Int, b: Int): Int {
        val lum = (r + g + b) / 3
        if (lum < 48 || lum > 210) return alpha
        // #505050 左右对齐到其它图标大约 230 的不透明度。
        val darkness = 255 - lum
        val mapped = (darkness * 230 / (255 - 80)).coerceIn(0, 240)
        return alpha * mapped / 255
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        return bitmap
    }
}
