package com.irvingguerra.litedash.feature.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.sceneview.SceneView
import io.github.sceneview.rememberModelInstance

/**
 * Real-time GLB vehicle preview. The asset is bundled in the application at
 * app/src/main/assets/models/minivan.glb and is shared by the map and car settings.
 */
@Composable
fun GlbVehiclePreview(modifier: Modifier = Modifier, scaleToUnits: Float = 1.8f) {
    SceneView(modifier = modifier) {
        rememberModelInstance(modelLoader, "models/minivan.glb")?.let { instance ->
            ModelNode(
                modelInstance = instance,
                scaleToUnits = scaleToUnits,
            )
        }
    }
}
