package com.irvingguerra.litedash.feature.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.rememberModelInstance

/**
 * Real-time GLB vehicle preview. The asset is bundled in the application at
 * app/src/main/assets/models/minivan.glb and is shared by the map and car settings.
 */
@Composable
fun GlbVehiclePreview(
    modifier: Modifier = Modifier,
    scaleToUnits: Float = 1.8f,
    transparent: Boolean = false,
    onModelReady: ((Boolean) -> Unit)? = null,
) {
    SceneView(
        modifier = modifier,
        surfaceType = if (transparent) SurfaceType.TextureSurface else SurfaceType.Surface,
        isOpaque = !transparent,
        cameraManipulator = null,
    ) {
        val instance = rememberModelInstance(modelLoader, "models/minivan.glb")
        LaunchedEffect(instance) { onModelReady?.invoke(instance != null) }
        instance?.let {
            ModelNode(
                modelInstance = it,
                scaleToUnits = scaleToUnits,
            )
        }
    }
}
