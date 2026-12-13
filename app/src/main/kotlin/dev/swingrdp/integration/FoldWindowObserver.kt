// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.graphics.Rect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class FoldWindowObserver(private val activity: Activity, private val update: (List<WorkspacePanes.Fold>) -> Unit) {
    private var collector: Job? = null

    fun start() {
        if (collector != null) return
        collector = CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { layout ->
                    update(layout.displayFeatures.filterIsInstance<FoldingFeature>().mapNotNull { feature ->
                        val halfOpen = feature.state == FoldingFeature.State.HALF_OPENED
                        if (!halfOpen && !feature.isSeparating && feature.occlusionType != FoldingFeature.OcclusionType.FULL) null
                        else WorkspacePanes.Fold(Rect(feature.bounds), feature.orientation == FoldingFeature.Orientation.VERTICAL)
                    })
                }
            } catch (_: UnsupportedOperationException) {
                update(emptyList())
            } catch (_: LinkageError) {
                update(emptyList())
            }
        }
    }

    fun stop() {
        collector?.cancel()
        collector = null
    }
}
