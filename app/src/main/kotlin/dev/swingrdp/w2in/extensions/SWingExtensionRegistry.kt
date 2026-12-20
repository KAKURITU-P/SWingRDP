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
    )

    private val byName = methods.associateBy { it.name }

    fun find(name: String): SWingMethodSpec? = byName[name]
}
