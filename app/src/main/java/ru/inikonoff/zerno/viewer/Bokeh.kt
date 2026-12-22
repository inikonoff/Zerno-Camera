package ru.inikonoff.zerno.viewer

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Soften low-contrast transitions with a small disk, using only the local RGB neighborhood. */
internal object Bokeh {
    fun apply(bitmap: Bitmap, amount: Int) {
        if (amount <= 0) return
        val strength = amount.coerceAtMost(100) / 100f
        val width = bitmap.width
        val height = bitmap.height
        val radius = (maxOf(width, height) * 0.0035f).roundToInt().coerceIn(1, 32)
        val diagonal = (radius * 0.707f).roundToInt().coerceAtLeast(1)
        // Keep the source neighborhood intact as completed rows are written back to the bitmap.
        val rows = Array(minOf(height, radius * 2 + 1)) { IntArray(width) }
        val output = IntArray(width)
        for (y in 0 until height) {
            val firstUnread = if (y == 0) 0 else y + radius
            val lastNeeded = minOf(height - 1, y + radius)
            for (sourceY in firstUnread..lastNeeded) {
                bitmap.getPixels(rows[sourceY % rows.size], 0, width, 0, sourceY, width, 1)
            }

            val center = rows[y % rows.size]
            val top = rows[(y - radius).coerceAtLeast(0) % rows.size]
            val bottom = rows[(y + radius).coerceAtMost(height - 1) % rows.size]
            val upper = rows[(y - diagonal).coerceAtLeast(0) % rows.size]
            val lower = rows[(y + diagonal).coerceAtMost(height - 1) % rows.size]
            for (x in 0 until width) {
                val left = (x - diagonal).coerceAtLeast(0)
                val right = (x + diagonal).coerceAtMost(width - 1)
                output[x] = soften(
                    center[x], center[(x - radius).coerceAtLeast(0)], center[(x + radius).coerceAtMost(width - 1)],
                    top[x], bottom[x], upper[left], upper[right], lower[left], lower[right], strength,
                )
            }
            bitmap.setPixels(output, 0, width, 0, y, width, 1)
        }
    }

    private fun soften(
        center: Int, left: Int, right: Int, top: Int, bottom: Int,
        upperLeft: Int, upperRight: Int, lowerLeft: Int, lowerRight: Int, strength: Float,
    ): Int {
        // Check the strongest change in any channel so saturated edges get the same protection.
        val range = maxOf(
            range(16, center, left, right, top, bottom, upperLeft, upperRight, lowerLeft, lowerRight),
            range(8, center, left, right, top, bottom, upperLeft, upperRight, lowerLeft, lowerRight),
            range(0, center, left, right, top, bottom, upperLeft, upperRight, lowerLeft, lowerRight),
        )
        if (range <= 1 || range >= 36) return center
        val edge = ((36f - range) / 24f).coerceAtMost(1f)
        val mix = strength * edge * edge
        val red = blend(16, center, left, right, top, bottom, upperLeft, upperRight, lowerLeft, lowerRight, mix)
        val green = blend(8, center, left, right, top, bottom, upperLeft, upperRight, lowerLeft, lowerRight, mix)
        val blue = blend(0, center, left, right, top, bottom, upperLeft, upperRight, lowerLeft, lowerRight, mix)
        return (center and -0x1000000) or (red shl 16) or (green shl 8) or blue
    }

    private fun range(shift: Int, center: Int, a: Int, b: Int, c: Int, d: Int, e: Int, f: Int, g: Int, h: Int): Int {
        val low = minOf(minOf(channel(center, shift), channel(a, shift), channel(b, shift)),
            minOf(channel(c, shift), channel(d, shift), channel(e, shift)),
            minOf(channel(f, shift), channel(g, shift), channel(h, shift)))
        val high = maxOf(maxOf(channel(center, shift), channel(a, shift), channel(b, shift)),
            maxOf(channel(c, shift), channel(d, shift), channel(e, shift)),
            maxOf(channel(f, shift), channel(g, shift), channel(h, shift)))
        return high - low
    }

    private fun blend(
        shift: Int, center: Int, a: Int, b: Int, c: Int, d: Int, e: Int, f: Int, g: Int, h: Int, mix: Float,
    ): Int {
        val original = channel(center, shift)
        val sum = channel(a, shift) + channel(b, shift) + channel(c, shift) + channel(d, shift) +
            channel(e, shift) + channel(f, shift) + channel(g, shift) + channel(h, shift)
        return (original + (sum - 8 * original) * (mix / 12f)).roundToInt()
    }

    private fun channel(pixel: Int, shift: Int): Int = (pixel ushr shift) and 255
}
