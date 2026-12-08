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
import androidx.compose.ui.graphics.drawscope.DrawScope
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
 */
@Composable
fun GlbVehiclePreview(
    modifier: Modifier = Modifier,
    scaleToUnits: Float = 1.8f,
    transparent: Boolean = false,
    onModelReady: ((Boolean) -> Unit)? = null,
) {
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val cameraNode = rememberCameraNode(engine) {
        position = Position(x = 0f, y = 1.65f, z = 3.2f)
        lookAt(Position(0f, 0f, 0f))
    }
    val modelRotation = remember { Rotation(y = 180f) }

    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val shadowCenter = Offset(size.width * 0.5f, size.height * 0.55f)
            val shadowWidth = size.width * 0.62f
            val shadowHeight = size.height * 0.13f
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.34f), Color.Black.copy(alpha = 0.12f), Color.Transparent),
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
                centerOrigin = Position(x = 0f, y = -1f, z = 0f),
                rotation = modelRotation,
            )
        }
        }
    }
}
