// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.function.Consumer

class SurfaceBindingTest {
    @Test
    fun theSameOwnerAndTargetAreNotReattached() {
        val binding = SurfaceBinding<String>()
        val renders = mutableListOf<String?>()
        val render = Consumer<String> { renders += it }
        binding.attach("owner", "surface", render)
        binding.attach("owner", "surface", render)
        binding.attach("owner", "other", render)
        binding.detach("wrong", render)
        binding.detach("owner", render)
        assertEquals(listOf("surface", "other", null), renders)
    }
}
