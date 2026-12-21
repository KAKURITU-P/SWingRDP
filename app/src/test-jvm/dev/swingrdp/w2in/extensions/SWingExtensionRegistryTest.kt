// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SWingExtensionRegistryTest {
    private fun spec(name: String) = SWingExtensionRegistry.find(name)

    @Test
    fun thePublishedMethodsAreRegistered() {
        assertEquals(
            listOf(
                "describe", "display.zoomBy", "display.panBy", "display.reset",
                "display.getState", "menu.open", "display.overlay.getState",
                "display.overlay.release", "display.overlay.requestLayout",
            ),
            SWingExtensionRegistry.methods.map { it.name },
        )
        assertNull(spec("display.other"))
    }

    @Test
    fun zoomValidatesItsSingleFiniteRange() {
        val method = spec("display.zoomBy")!!
        assertNotNull(method)
        assertEquals(1.2f, method.validate(mapOf("factor" to 1.2)).getValue("factor"))
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(emptyMap())
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("factor" to 0.4))
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("factor" to 2.1))
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("factor" to Double.NaN))
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("factor" to 1.0, "extra" to 1.0))
        }
    }

    @Test
    fun panValidatesBothAxes() {
        val method = spec("display.panBy")!!
        val value = method.validate(mapOf("dxRatio" to -1.0, "dyRatio" to 0.5))
        assertEquals(-1f, value.getValue("dxRatio"))
        assertEquals(0.5f, value.getValue("dyRatio"))
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("dxRatio" to 1.0))
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("dxRatio" to 2.0, "dyRatio" to 0.0))
        }
    }

    @Test
    fun resetAndStateTakeNoParameters() {
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            spec("display.reset")!!.validate(mapOf("x" to 1.0))
        }
        assertEquals(emptyMap<String, Any?>(), spec("display.getState")!!.validate(emptyMap()))
        assertEquals(
            SWingExtensionManifest.ZOOM_PERMISSION,
            spec("display.getState")!!.permission,
        )
    }

    @Test
    fun menuOpenTakesNoParameters() {
        val method = spec("menu.open")!!
        assertEquals(SWingExtensionManifest.MENU_OPEN_PERMISSION, method.permission)
        assertEquals(emptyMap<String, Any?>(), method.validate(emptyMap()))
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("x" to 1.0))
        }
    }

    @Test
    fun overlayValidatesModeInsetsAndDpr() {
        val method = spec("display.overlay.requestLayout")!!
        val value = method.validate(
            mapOf(
                "mode" to "overlay",
                "preferredInsetsCss" to mapOf(
                    "left" to 10.0, "top" to 20.0, "right" to 30.0, "bottom" to 40.0,
                ),
                "devicePixelRatio" to 2.0,
            ),
        )
        assertEquals("overlay", value["mode"])
        assertEquals(2f, value["devicePixelRatio"])
        assertEquals(
            SWingOverlayInsetsCss(10f, 20f, 30f, 40f),
            value["preferredInsetsCss"],
        )
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(emptyMap())
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("mode" to "full"))
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("mode" to "overlay", "devicePixelRatio" to 9.0))
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(
                mapOf(
                    "mode" to "overlay",
                    "preferredInsetsCss" to mapOf(
                        "left" to -1.0, "top" to 0.0, "right" to 0.0, "bottom" to 0.0,
                    ),
                ),
            )
        }
        assertThrows(SWingExtensionRegistry.InvalidArgument::class.java) {
            method.validate(mapOf("mode" to "overlay", "extra" to 1.0))
        }
    }

    @Test
    fun describeNeedsNoPermissionButDisplayDoes() {
        assertNull(spec("describe")!!.permission)
        assertEquals(
            SWingExtensionManifest.ZOOM_PERMISSION,
            spec("display.zoomBy")!!.permission,
        )
    }
}
