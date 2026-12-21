// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

internal data class SWingMethodSpec(
    val name: String,
    val permission: String?,
    val validate: (Map<String, Any?>) -> Map<String, Any?>,
)

/**
 * Explicit allow-list of extension methods. There is no reflection or
 * arbitrary host method dispatch.
 */
internal object SWingExtensionRegistry {
    const val CONTRACT_VERSION = "1.0"
    const val MAX_MESSAGE_BYTES = 16 * 1024
    const val MAX_REQUEST_ID = 64
    const val MAX_PENDING = 8

    class InvalidArgument(message: String) : Exception(message)

    private fun empty(params: Map<String, Any?>): Map<String, Any?> {
        if (params.isNotEmpty()) throw InvalidArgument("no parameters are accepted")
        return emptyMap()
    }

    private fun number(params: Map<String, Any?>, key: String, range: ClosedFloatingPointRange<Float>): Float {
        val value = params[key] as? Double
            ?: throw InvalidArgument("$key must be a finite number")
        if (!value.isFinite()) throw InvalidArgument("$key must be a finite number")
        if (value < range.start.toDouble() || value > range.endInclusive.toDouble()) {
            throw InvalidArgument("$key is out of range")
        }
        return value.toFloat()
    }

    private fun overlayInsets(params: Map<String, Any?>): SWingOverlayInsetsCss? {
        val raw = params["preferredInsetsCss"] ?: return null
        val map = raw as? Map<*, *>
            ?: throw InvalidArgument("preferredInsetsCss must be an object")
        if (map.keys.map { it.toString() }.toSet() != setOf("left", "top", "right", "bottom")) {
            throw InvalidArgument("preferredInsetsCss needs left, top, right and bottom")
        }
        fun value(name: String): Float {
            val number = map[name] as? Double
                ?: throw InvalidArgument("$name must be a finite number")
            if (!number.isFinite() || number < 0.0 || number > 4096.0) {
                throw InvalidArgument("$name is out of range")
            }
            return number.toFloat()
        }
        return SWingOverlayInsetsCss(value("left"), value("top"), value("right"), value("bottom"))
    }

    val methods: List<SWingMethodSpec> = listOf(
        SWingMethodSpec("describe", null, ::empty),
        SWingMethodSpec("display.zoomBy", SWingExtensionManifest.ZOOM_PERMISSION) { params ->
            if (params.keys != setOf("factor")) throw InvalidArgument("factor is required")
            mapOf("factor" to number(params, "factor", 0.5f..2.0f))
        },
        SWingMethodSpec("display.panBy", SWingExtensionManifest.ZOOM_PERMISSION) { params ->
            if (params.keys != setOf("dxRatio", "dyRatio")) {
                throw InvalidArgument("dxRatio and dyRatio are required")
            }
            mapOf(
                "dxRatio" to number(params, "dxRatio", -1f..1f),
                "dyRatio" to number(params, "dyRatio", -1f..1f),
            )
        },
        SWingMethodSpec("display.reset", SWingExtensionManifest.ZOOM_PERMISSION, ::empty),
        SWingMethodSpec("display.getState", SWingExtensionManifest.ZOOM_PERMISSION, ::empty),
        SWingMethodSpec("menu.open", SWingExtensionManifest.MENU_OPEN_PERMISSION, ::empty),
        SWingMethodSpec("display.overlay.getState", SWingExtensionManifest.OVERLAY_PERMISSION, ::empty),
        SWingMethodSpec("display.overlay.release", SWingExtensionManifest.OVERLAY_PERMISSION, ::empty),
        SWingMethodSpec("display.overlay.requestLayout", SWingExtensionManifest.OVERLAY_PERMISSION) { params ->
            val allowed = setOf("mode", "preferredInsetsCss", "devicePixelRatio")
            if (params.keys - allowed != emptySet<String>() || "mode" !in params) {
                throw InvalidArgument("mode is required")
            }
            val mode = params["mode"] as? String
                ?: throw InvalidArgument("mode must be a string")
            if (mode !in setOf("auto", "overlay", "split")) {
                throw InvalidArgument("mode must be auto, overlay or split")
            }
            val dpr = when (val raw = params["devicePixelRatio"]) {
                null -> 0f
                is Double -> {
                    if (!raw.isFinite() || raw < 0.5 || raw > 4.0) {
                        throw InvalidArgument("devicePixelRatio is out of range")
                    }
                    raw.toFloat()
                }
                else -> throw InvalidArgument("devicePixelRatio must be a number")
            }
            val insets = overlayInsets(params)
            mapOf("mode" to mode, "preferredInsetsCss" to insets, "devicePixelRatio" to dpr)
        },
    )

    private val byName = methods.associateBy { it.name }

    fun find(name: String): SWingMethodSpec? = byName[name]
}
