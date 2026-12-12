// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import kotlin.math.min

/** Negotiated desktop dimensions and display viewport are independent of the workspace split. */
internal object DesktopSize {
    val modes = listOf("auto", "16:9", "16:10", "4:3", "21:9", "custom ratio",
        "1920x1080", "1600x900", "1280x720", "custom pixels")

    fun normalize(value: String): String? {
        val normalized = value.trim().lowercase()
        if (normalized == "auto") return normalized
        val separator = if (':' in normalized) ':' else 'x'
        val parts = normalized.split(separator)
        if (parts.size != 2) return null
        val width = parts[0].trim().toIntOrNull() ?: return null
        val height = parts[1].trim().toIntOrNull() ?: return null
        if (separator == 'x') return if (width in 640..3840 && height in 480..2160) width.toString() + "x" + height else null
        if (width !in 1..64 || height !in 1..64 || width * 2 < height || width > height * 4) return null
        var a = width
        var b = height
        while (b != 0) { val remainder = a % b; a = b; b = remainder }
        return (width / a).toString() + ":" + height / a
    }

    fun request(value: String, viewportWidth: Int, viewportHeight: Int): Pair<Int, Int> {
        val mode = normalize(value) ?: "auto"
        if ('x' in mode) return mode.split('x').let { it[0].toInt() to it[1].toInt() }
        if (mode == "auto") return viewportWidth.coerceIn(640, 3840) to viewportHeight.coerceIn(480, 2160)
        val (w, h) = mode.split(':').map(String::toInt)
        val minimum = maxOf((640 + w - 1) / w, (480 + h - 1) / h)
        val maximum = min(3840 / w, 2160 / h)
        val scale = min(viewportWidth / w, viewportHeight / h).coerceIn(minimum, maximum)
        return w * scale to h * scale
    }

    fun coordinate(point: Float, extent: Int, desktop: Int): Int =
        if (extent <= 1 || desktop <= 1) 0
        else (point * (desktop - 1) / (extent - 1) + .5f).toInt().coerceIn(0, desktop - 1)
}
