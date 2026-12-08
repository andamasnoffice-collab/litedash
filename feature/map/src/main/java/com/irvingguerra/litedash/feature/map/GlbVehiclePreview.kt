package com.irvingguerra.litedash.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader

/**
 * GLB vehicle rendered from a fixed elevated rear camera. The model pivot is moved to
 * the bottom of its bounds so the GPS anchor represents the tyre contact plane rather
 * than the geometric centre (which made the vehicle look like it was floating).
 *
 * Camera is placed slightly high and back so the road under the tyres reads as the
 * contact plane when the overlay is bottom-biased onto the map focus point.
 */
@Composable
fun GlbVehiclePreview(
    modifier: Modifier = Modifier,
    scaleToUnits: Float = 2.0f,
    transparent: Boolean = false,
    onModelReady: ((Boolean) -> Unit)? = null,
) {
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    // Elevated rear three-quarter: origin (tyre plane after centerOrigin) sits near
    // the lower-middle of the frame so the Compose offset can pin it to the road.
    val cameraNode = rememberCameraNode(engine) {
        position = Position(x = 0f, y = 1.35f, z = 2.85f)
        lookAt(Position(0f, 0.15f, 0f))
    }
    val modelRotation = remember { Rotation(y = 180f) }

    Box(modifier) {
        // Soft ground shadow under the vehicle (drawn behind the transparent SceneView).
        Canvas(Modifier.fillMaxSize()) {
            val shadowCenter = Offset(size.width * 0.5f, size.height * 0.72f)
            val shadowWidth = size.width * 0.58f
            val shadowHeight = size.height * 0.11f
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.38f),
                        Color.Black.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = shadowCenter,
                    radius = shadowWidth * 0.55f,
                ),
                topLeft = Offset(shadowCenter.x - shadowWidth / 2f, shadowCenter.y - shadowHeight / 2f),
                size = Size(shadowWidth, shadowHeight),
            )
        }
        SceneView(
            modifier = Modifier.fillMaxSize(),
            engine = engine,
            modelLoader = modelLoader,
            cameraNode = cameraNode,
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
                    // Shift pivot to the bottom of the model AABB so (0,0,0) is the
                    // tyre contact plane instead of the geometric centre.
                    centerOrigin = Position(x = 0f, y = -1f, z = 0f),
                    rotation = modelRotation,
                )
            }
        }
    }
}
