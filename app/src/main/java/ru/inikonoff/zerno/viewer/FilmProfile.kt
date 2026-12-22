package ru.inikonoff.zerno.viewer

import android.graphics.Bitmap
import net.sourceforge.opencamera.R
import kotlin.math.roundToInt

internal enum class FilmProfile(
    val label: Int,
    private val saturation: Float,
    private val contrast: Float,
    private val shadowLift: Float,
    private val warmth: Float,
) {
    SOFT_LIGHT(R.string.zerno_film_soft_light, 0.85f, 0.88f, 0.035f, 0.015f),
    WARM_DAY(R.string.zerno_film_warm_day, 1.12f, 1.14f, 0.015f, 0.052f),
    OVERCAST(R.string.zerno_film_overcast, 1.03f, 1.05f, 0.024f, -0.044f),
    BRIGHT_SLIDE(R.string.zerno_film_bright_slide, 1.30f, 1.29f, 0f, -0.012f),
    NIGHT_LIGHT(R.string.zerno_film_night_light, 0.96f, 1.12f, 0.021f, 0f),
    SILVER(R.string.zerno_film_silver, 0f, 1.15f, 0.022f, 0f);

    /** Apply the same transform at preview and export resolution, with one row of scratch space. */
    fun apply(bitmap: Bitmap, strength: Int) {
        val mix = strength.coerceIn(0, 100) / 100f
        if (mix == 0f) return

        val curve = FloatArray(256) { value ->
            val x = value / 255f
            val midtoneWeight = 4f * x * (1f - x)
            (x + (contrast - 1f) * (x - 0.5f) * midtoneWeight +
                shadowLift * (1f - x) * (1f - x)) * 255f
        }
        val glow = if (this == NIGHT_LIGHT) HighlightGlow(bitmap) else null
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            for (x in row.indices) {
                val pixel = row[x]
                val red = (pixel shr 16) and 255
                val green = (pixel shr 8) and 255
                val blue = pixel and 255
                val luminance = if (this == SILVER) {
                    0.32f * red + 0.59f * green + 0.09f * blue
                } else {
                    0.213f * red + 0.715f * green + 0.072f * blue
                }
                val tone = curve[luminance.roundToInt().coerceIn(0, 255)]
                val level = luminance / 255f
                val tint = (if (this == NIGHT_LIGHT) 0.16f * (level - 0.58f) else warmth) *
                    4f * luminance * (1f - level)
                val halo = (glow?.at(x, y) ?: 0f) * (1f - level)
                val r = blend(red, tone + saturation * (red - luminance) + tint + 32f * halo, mix)
                val g = blend(green, tone + saturation * (green - luminance) + 8f * halo, mix)
                val b = blend(blue, tone + saturation * (blue - luminance) - tint, mix)
                row[x] = (pixel and -0x1000000) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
    }

    private fun blend(original: Int, edited: Float, mix: Float): Int =
        (original + (edited.coerceIn(0f, 255f) - original) * mix).roundToInt()
}


/** A soft mask of bright sources. Its radius scales with the photo, including in the preview. */
private class HighlightGlow(bitmap: Bitmap) {
    private val scale = minOf(1f, 192f / maxOf(bitmap.width, bitmap.height))
    private val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    private val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    private val stepX = width.toFloat() / bitmap.width
    private val stepY = height.toFloat() / bitmap.height
    private val mask: FloatArray

    init {
        val sample = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val pixels = IntArray(width * height)
        try {
            sample.getPixels(pixels, 0, width, 0, 0, width, height)
        } finally {
            if (sample !== bitmap) sample.recycle()
        }
        val lights = FloatArray(pixels.size) { i ->
            val pixel = pixels[i]
            val red = (pixel shr 16) and 255
            val green = (pixel shr 8) and 255
            val blue = pixel and 255
            val brightness = 0.213f * red + 0.715f * green + 0.072f * blue
            ((brightness - 205f) / 50f).coerceIn(0f, 1f)
        }
        mask = blur(blur(lights, horizontal = true), horizontal = false)
    }

    private fun blur(input: FloatArray, horizontal: Boolean): FloatArray {
        val stride = if (horizontal) 1 else width
        val weights = intArrayOf(1, 4, 6, 4, 1)
        return FloatArray(input.size) { index ->
            val coordinate = if (horizontal) index % width else index / width
            val last = if (horizontal) width - 1 else height - 1
            val origin = index - coordinate * stride
            var sum = 0f
            for (offset in -2..2) {
                val sample = (coordinate + offset).coerceIn(0, last)
                sum += weights[offset + 2] * input[origin + sample * stride]
            }
            sum / 16f
        }
    }

    fun at(x: Int, y: Int): Float {
        val sampleX = ((x + 0.5f) * stepX - 0.5f).coerceIn(0f, width - 1f)
        val sampleY = ((y + 0.5f) * stepY - 0.5f).coerceIn(0f, height - 1f)
        val left = sampleX.toInt()
        val top = sampleY.toInt()
        val right = minOf(left + 1, width - 1)
        val bottom = minOf(top + 1, height - 1)
        val fractionX = sampleX - left
        val fractionY = sampleY - top
        val upper = mask[top * width + left] * (1f - fractionX) + mask[top * width + right] * fractionX
        val lower = mask[bottom * width + left] * (1f - fractionX) + mask[bottom * width + right] * fractionX
        return upper * (1f - fractionY) + lower * fractionY
    }
}
