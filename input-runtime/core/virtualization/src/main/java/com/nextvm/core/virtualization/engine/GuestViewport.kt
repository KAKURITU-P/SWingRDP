// SPDX-License-Identifier: Apache-2.0
package com.nextvm.core.virtualization.engine

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics

/** Configuration of the logical Input screen. The view is measured at this actual surface size. */
internal object GuestViewport {
    const val EXTRA = "dev.swingrdp.input.VIEWPORT"

    @Suppress("DEPRECATION")
    fun apply(resources: Resources, viewport: IntArray?) {
        if (viewport == null || viewport.size != 3) return
        val (width, height, dpi) = viewport
        if (width !in 1..8192 || height !in 1..8192 || dpi !in 72..1000) return
        val metrics = DisplayMetrics().apply {
            setTo(resources.displayMetrics)
            widthPixels = width
            heightPixels = height
            densityDpi = dpi
            density = dpi / 160f
        }
        val config = Configuration(resources.configuration).apply {
            screenWidthDp = (width / metrics.density).toInt().coerceAtLeast(1)
            screenHeightDp = (height / metrics.density).toInt().coerceAtLeast(1)
            smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
            densityDpi = dpi
            orientation = if (width > height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            val size = when {
                smallestScreenWidthDp >= 720 -> Configuration.SCREENLAYOUT_SIZE_XLARGE
                smallestScreenWidthDp >= 600 -> Configuration.SCREENLAYOUT_SIZE_LARGE
                smallestScreenWidthDp >= 320 -> Configuration.SCREENLAYOUT_SIZE_NORMAL
                else -> Configuration.SCREENLAYOUT_SIZE_SMALL
            }
            screenLayout = (screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK.inv()) or size
        }
        resources.updateConfiguration(config, metrics)
    }
}
