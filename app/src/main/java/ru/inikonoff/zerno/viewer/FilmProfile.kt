package ru.inikonoff.zerno.viewer

import android.graphics.Bitmap
import net.sourceforge.opencamera.R
import kotlin.math.roundToInt

internal enum class MonoFilter(val label: Int, val red: Float, val green: Float) {
    NEUTRAL(R.string.zerno_film_filter_neutral, 0f, 0f),
    YELLOW(R.string.zerno_film_filter_yellow, 0.42f, 0.52f),
    RED(R.string.zerno_film_filter_red, 0.76f, 0.22f),
    GREEN(R.string.zerno_film_filter_green, 0.14f, 0.80f),
}

internal data class FilmAdjustments(
    val strength: Int = 100,
    val matte: Int = 0,
    val bokeh: Int = 0,
    val highlights: Int = 0,
    val grain: Int = 0,
    val monoFilter: MonoFilter = MonoFilter.NEUTRAL,
)

internal enum class FilmProfile(
    val label: Int,
    private val saturation: Float,
    private val contrast: Float,
    private val shadowLift: Float,
    private val warmth: Float,
    private val highlightSoftness: Float = 0f,
    private val coolShadows: Float = 0f,
    private val mutedBlues: Float = 0f,
    private val grain: Float = 0f,
    private val monoRed: Float = 0.213f,
    private val monoGreen: Float = 0.715f,
    private val haloStrength: Float = 0f,
) {
    SOFT_LIGHT(R.string.zerno_film_soft_light, 0.85f, 0.88f, 0.035f, 0.015f),
    WARM_DAY(R.string.zerno_film_warm_day, 1.12f, 1.14f, 0.015f, 0.052f),
    OVERCAST(R.string.zerno_film_overcast, 1.03f, 1.05f, 0.024f, -0.044f),
    BRIGHT_SLIDE(R.string.zerno_film_bright_slide, 1.30f, 1.29f, 0f, -0.012f),
    NIGHT_LIGHT(R.string.zerno_film_night_light, 0.96f, 1.12f, 0.021f, 0f, haloStrength = 32f),
    COAST(R.string.zerno_film_coast, 1.03f, 1.31f, 0.014f, 0.043f,
        highlightSoftness = 0.046f, coolShadows = 0.066f, mutedBlues = 0.28f, grain = 5f),
    DUSTY_SUN(R.string.zerno_film_dusty_sun, 0.83f, 1.22f, 0.030f, 0.070f,
        highlightSoftness = 0.066f, coolShadows = 0.037f, mutedBlues = 0.44f, grain = 8f),
    AMBER_DUSK(R.string.zerno_film_amber_dusk, 1.12f, 1.46f, 0.005f, 0.090f,
        highlightSoftness = 0.036f, coolShadows = 0.036f, mutedBlues = 0.29f, grain = 4f, haloStrength = 43f),
    SILVER(R.string.zerno_film_silver, 0f, 1.15f, 0.022f, 0f, monoRed = 0.32f, monoGreen = 0.59f),
    SOFT_MONO(R.string.zerno_film_soft_mono, 0f, 0.82f, 0.049f, 0f,
        highlightSoftness = 0.074f, grain = 3f, monoRed = 0.27f, monoGreen = 0.56f),
    DEEP_MONO(R.string.zerno_film_deep_mono, 0f, 1.44f, 0.005f, 0f,
        highlightSoftness = 0.026f, grain = 9f, monoRed = 0.50f, monoGreen = 0.46f);

    val isMonochrome: Boolean get() = saturation == 0f

    /** Apply the same transform at preview and export resolution, with one row of scratch space. */
    fun apply(bitmap: Bitmap, adjustments: FilmAdjustments) {
        Bokeh.apply(bitmap, adjustments.bokeh)
        val mix = adjustments.strength.coerceIn(0, 100) / 100f
        if (mix == 0f) return

        val matteLift = (20f / 255f - shadowLift).coerceAtLeast(0f) * adjustments.matte / 100f
        val highlightRollOff = 0.10f * adjustments.highlights / 100f
        val grainAmount = if (adjustments.grain < 0) {
            grain * (1f + adjustments.grain / 100f)
        } else {
            grain + (16f - grain) * adjustments.grain / 100f
        }
        val filter = adjustments.monoFilter.takeIf { isMonochrome && it != MonoFilter.NEUTRAL }
        val redWeight = filter?.red ?: monoRed
        val greenWeight = filter?.green ?: monoGreen
        val blueWeight = 1f - redWeight - greenWeight
        val curve = FloatArray(256) { value ->
            val x = value / 255f
            val midtoneWeight = 4f * x * (1f - x)
            val tone = x + (contrast - 1f) * (x - 0.5f) * midtoneWeight +
                shadowLift * (1f - x) * (1f - x) - highlightSoftness * x * x * x * x
            // Remap the preset's output toe so even a steep preset keeps its tone ordering.
            val toe = ((0.35f - tone) / (0.35f - shadowLift)).coerceIn(0f, 1f)
            val shoulder = ((tone - 0.55f) / 0.45f).coerceIn(0f, 1f)
            (tone + matteLift * toe * toe - highlightRollOff * shoulder * shoulder) * 255f
        }
        val glow = if (haloStrength > 0f) HighlightGlow(bitmap) else null
        // Use a fixed reference scale so the grain keeps roughly the same size in the preview and export.
        val grainScale = 1100f / maxOf(bitmap.width, bitmap.height)
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            for (x in row.indices) {
                val pixel = row[x]
                val red = (pixel shr 16) and 255
                val green = (pixel shr 8) and 255
                val blue = pixel and 255
                val luminance = redWeight * red + greenWeight * green + blueWeight * blue
                val level = luminance / 255f
                val texture = if (grainAmount > 0f) {
                    grainAmount * grainNoise((x * grainScale).toInt(), (y * grainScale).toInt()) *
                        (0.25f + 3f * level * (1f - level))
                } else 0f
                val tone = curve[luminance.roundToInt().coerceIn(0, 255)] + texture
                val blueDominance = (blue - maxOf(red, green)).coerceAtLeast(0) / 255f
                val chroma = saturation * (1f - mutedBlues * blueDominance)
                val shadowTint = coolShadows * 255f * 6.75f * level * (1f - level) * (1f - level)
                val tint = (if (this == NIGHT_LIGHT) 0.16f * (level - 0.58f) else warmth) *
                    4f * luminance * (1f - level)
                val halo = (glow?.at(x, y) ?: 0f) * (1f - level) * haloStrength
                val r = blend(red, tone + chroma * (red - luminance) + tint - shadowTint + halo, mix)
                val g = blend(green, tone + chroma * (green - luminance) + 0.22f * shadowTint + 0.25f * halo, mix)
                val b = blend(blue, tone + chroma * (blue - luminance) - tint + 0.75f * shadowTint, mix)
                row[x] = (pixel and -0x1000000) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
    }

    private fun grainNoise(x: Int, y: Int): Float {
        var hash = x * 374761393 + y * 668265263
        hash = (hash xor (hash ushr 13)) * 1274126177
        hash = hash xor (hash ushr 16)
        return ((hash and 255) - ((hash ushr 8) and 255)) / 255f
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
