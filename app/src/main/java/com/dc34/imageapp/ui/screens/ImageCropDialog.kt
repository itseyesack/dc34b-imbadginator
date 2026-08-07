package com.dc34.imageapp.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun ImageCropDialog(
    sourceBitmap: Bitmap,
    onDismiss: () -> Unit,
    onCropApplied: (Bitmap) -> Unit
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var rotationDegrees by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current

    // Convert source bitmap to ImageBitmap for preview
    val imageBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Crop & Frame Image (1:1)",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "Pinch or use slider to zoom. Drag to pan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 1:1 Viewport Box
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                        .clipToBounds()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                zoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                                panX += pan.x / density.density
                                panY += pan.y / density.density
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Crop source",
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = panX * density.density
                                translationY = panY * density.density
                                rotationZ = rotationDegrees
                            }
                    )

                    // Overlay grid guidelines
                    Column(modifier = Modifier.fillMaxSize()) {
                        Spacer(modifier = Modifier.weight(1f))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.3f), thickness = 1.dp)
                        Spacer(modifier = Modifier.weight(1f))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.3f), thickness = 1.dp)
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxSize()) {
                        Spacer(modifier = Modifier.weight(1f))
                        VerticalDivider(
                            color = Color.White.copy(alpha = 0.3f),
                            thickness = 1.dp,
                            modifier = Modifier.fillMaxHeight().width(1.dp)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        VerticalDivider(
                            color = Color.White.copy(alpha = 0.3f),
                            thickness = 1.dp,
                            modifier = Modifier.fillMaxHeight().width(1.dp)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                // Zoom Slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.ZoomOut,
                        contentDescription = "Zoom Out",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = zoom,
                        onValueChange = { zoom = it },
                        valueRange = 1f..5f,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.Default.ZoomIn,
                        contentDescription = "Zoom In",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Quick Controls: Rotate & Reset
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { rotationDegrees = (rotationDegrees + 90f) % 360f },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate")
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate 90°")
                    }

                    OutlinedButton(
                        onClick = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                            rotationDegrees = 0f
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "Reset")
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }

                // Action Buttons: Cancel / Apply
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            val cropped = cropAndScaleBitmap(
                                source = sourceBitmap,
                                zoom = zoom,
                                panXDp = panX,
                                panYDp = panY,
                                rotationDegrees = rotationDegrees,
                                viewportSizeDp = 260f,
                                targetSize = 128
                            )
                            onCropApplied(cropped)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Crop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Apply Crop")
                    }
                }
            }
        }
    }
}

/**
 * Mathematically precise crop function that maps the interactive viewport to target 128x128 bitmap.
 */
private fun cropAndScaleBitmap(
    source: Bitmap,
    zoom: Float,
    panXDp: Float,
    panYDp: Float,
    rotationDegrees: Float,
    viewportSizeDp: Float,
    targetSize: Int = 128
): Bitmap {
    val target = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(target)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Base scale to fit image into target square
    val baseScale = maxOf(targetSize.toFloat() / source.width, targetSize.toFloat() / source.height)
    val totalScale = baseScale * zoom

    // Convert pan offset from viewport DP space to target 128px canvas space
    val panXCanvas = (panXDp / viewportSizeDp) * targetSize
    val panYCanvas = (panYDp / viewportSizeDp) * targetSize

    val matrix = Matrix()
    matrix.postTranslate(-source.width / 2f, -source.height / 2f)
    matrix.postRotate(rotationDegrees)
    matrix.postScale(totalScale, totalScale)
    matrix.postTranslate(targetSize / 2f + panXCanvas, targetSize / 2f + panYCanvas)

    canvas.drawBitmap(source, matrix, paint)
    return target
}
