package by.belgeeby.linkbridge.car

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Software bitmap blur: works when a menu is captured with Canvas as well. */
internal class MenuWallpaperBlur(private val original: Bitmap) {
    private val ratio = minOf(1f, 480f / maxOf(original.width, original.height))
    private val width = (original.width * ratio).roundToInt().coerceAtLeast(1)
    private val height = (original.height * ratio).roundToInt().coerceAtLeast(1)
    private val input = IntArray(width * height)
    private val workA = IntArray(input.size)
    private val workB = IntArray(input.size)
    private var lastLevel = 0
    private var lastBitmap = original

    init {
        val small = Bitmap.createScaledBitmap(original, width, height, true)
        small.getPixels(input, 0, width, 0, 0, width, height)
        if (small !== original) small.recycle()
    }

    fun render(percent: Int): Bitmap {
        val level = percent.coerceIn(0, 100)
        if (level == lastLevel) return lastBitmap
        if (level == 0) {
            lastLevel = 0
            lastBitmap = original
            return original
        }

        val radius = (level * 0.22f).roundToInt().coerceAtLeast(1)
        // Always start with the original pixels; blur never accumulates.
        pass(input, workA, radius, true)
        pass(workA, workB, radius, false)
        repeat(2) {
            pass(workB, workA, radius, true)
            pass(workA, workB, radius, false)
        }

        lastBitmap = Bitmap.createBitmap(workB, width, height, Bitmap.Config.ARGB_8888)
        lastLevel = level
        return lastBitmap
    }

    private fun pass(src: IntArray, dst: IntArray, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val stride = if (horizontal) 1 else width
        val count = radius * 2 + 1

        for (line in 0 until lines) {
            val base = if (horizontal) line * width else line
            var a = 0
            var r = 0
            var g = 0
            var b = 0

            for (i in -radius..radius) {
                val c = src[base + i.coerceIn(0, length - 1) * stride]
                a += c ushr 24
                r += (c ushr 16) and 255
                g += (c ushr 8) and 255
                b += c and 255
            }

            for (i in 0 until length) {
                dst[base + i * stride] = ((a / count) shl 24) or
                    ((r / count) shl 16) or ((g / count) shl 8) or (b / count)

                val leaving = src[base + (i - radius).coerceIn(0, length - 1) * stride]
                val entering = src[base + (i + radius + 1).coerceIn(0, length - 1) * stride]
                a += (entering ushr 24) - (leaving ushr 24)
                r += ((entering ushr 16) and 255) - ((leaving ushr 16) and 255)
                g += ((entering ushr 8) and 255) - ((leaving ushr 8) and 255)
                b += (entering and 255) - (leaving and 255)
            }
        }
    }
}
