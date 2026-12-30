package com.boringdroid.systemui.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache

/**
 * 把状态图标里的低饱和笔画改成目标墨色，保留红色未读点这类高饱和语义色。
 * 新状态图标都是同一种 #3F4650 矢量，只有带红点的通知图标需要走这里。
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
            if (saturation < 0.22f) {
                val outAlpha = alpha * tintAlpha / 255
                pixels[i] = (outAlpha shl 24) or (tr shl 16) or (tg shl 8) or tb
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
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
