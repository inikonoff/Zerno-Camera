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
                // Keep the warmth mostly in the midtones and preserve neutral whites.
                val tint = warmth * 4f * luminance * (1f - luminance / 255f)
                val r = blend(red, tone + saturation * (red - luminance) + tint, mix)
                val g = blend(green, tone + saturation * (green - luminance), mix)
                val b = blend(blue, tone + saturation * (blue - luminance) - tint, mix)
                row[x] = (pixel and -0x1000000) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
    }

    private fun blend(original: Int, edited: Float, mix: Float): Int =
        (original + (edited.coerceIn(0f, 255f) - original) * mix).roundToInt()
}
