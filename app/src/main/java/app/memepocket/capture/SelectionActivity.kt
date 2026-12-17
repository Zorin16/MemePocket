package app.memepocket.capture

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val Ink = Color(0xFF1A1A1A)
private val Cream = Color(0xFFFFF6E5)
private val Sunny = Color(0xFFFFD028)
private val Coral = Color(0xFFFF5A4E)
private val Teal = Color(0xFF14B8A6)

/**
 * Shows the frozen screen and lets the user drag a rectangle over just the
 * meme. Corners can be dragged to adjust; dragging inside moves the box;
 * dragging elsewhere starts a fresh selection.
 */
class SelectionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bitmap = CaptureSession.bitmap
        if (bitmap == null) {
            finish()
            return
        }
        setContent {
            SelectionScreen(
                bitmap = bitmap,
                onCancel = {
                    CaptureSession.clear()
                    finish()
                },
                onAction = { crop, action ->
                    when (action) {
                        Action.SAVE -> {
                            val item = CaptureController.saveCrop(
                                this, crop, forceCopy = false, showPreview = true,
                            )
                            if (item != null) {
                                CaptureController.toast(this, "Saved in MemePocket")
                            }
                        }
                        Action.COPY -> {
                            val item = CaptureController.saveCrop(
                                this, crop, forceCopy = true, showPreview = true,
                            )
                            if (item != null) {
                                CaptureController.toast(this, "Copied + saved")
                            }
                        }
                        Action.SHARE -> {
                            val item = CaptureController.saveCrop(
                                this, crop, forceCopy = false, showPreview = false,
                            )
                            if (item != null) {
                                CaptureController.share(this, listOf(item))
                            }
                        }
                    }
                    CaptureSession.clear()
                    finish()
                },
            )
        }
    }

    enum class Action { SAVE, COPY, SHARE }
}

private enum class DragMode { NEW, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

@Composable
private fun SelectionScreen(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onAction: (Bitmap, SelectionActivity.Action) -> Unit,
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current
    val handleRadiusPx = with(density) { 34.dp.toPx() }

    // Back cancels the clip instead of leaving a stale frozen screen.
    BackHandler { onCancel() }

    // Entrance choreography: frozen screen fades in, corner handles pop,
    // hint + toolbar slide in. All under ~350 ms.
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val imageAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(280),
        label = "frozenFade",
    )
    val handlePop by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(340),
        label = "handlePop",
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val viewW = with(density) { maxWidth.toPx() }
        val viewH = with(density) { maxHeight.toPx() }

        var selection by remember {
            mutableStateOf(
                Rect(
                    left = viewW * 0.08f,
                    top = viewH * 0.18f,
                    right = viewW * 0.92f,
                    bottom = viewH * 0.72f,
                ),
            )
        }
        var dragMode by remember { mutableStateOf(DragMode.NEW) }
        var dragAnchor by remember { mutableStateOf(Offset.Zero) }

        fun clampRect(rect: Rect): Rect {
            val left = rect.left.coerceIn(0f, viewW - 24f)
            val top = rect.top.coerceIn(0f, viewH - 24f)
            val right = rect.right.coerceIn(left + 24f, viewW)
            val bottom = rect.bottom.coerceIn(top + 24f, viewH)
            return Rect(left, top, right, bottom)
        }

        fun cropBitmap(): Bitmap {
            val scaleX = bitmap.width / viewW
            val scaleY = bitmap.height / viewH
            val x = (selection.left * scaleX).toInt().coerceIn(0, bitmap.width - 1)
            val y = (selection.top * scaleY).toInt().coerceIn(0, bitmap.height - 1)
            val w = (selection.width * scaleX).toInt().coerceIn(1, bitmap.width - x)
            val h = (selection.height * scaleY).toInt().coerceIn(1, bitmap.height - y)
            return Bitmap.createBitmap(bitmap, x, y, w, h)
        }

        Image(
            bitmap = imageBitmap,
            contentDescription = "Frozen screen — drag to select the meme",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize().alpha(imageAlpha),
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(viewW, viewH) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val corners = listOf(
                                DragMode.TOP_LEFT to selection.topLeft,
                                DragMode.TOP_RIGHT to selection.topRight,
                                DragMode.BOTTOM_LEFT to selection.bottomLeft,
                                DragMode.BOTTOM_RIGHT to selection.bottomRight,
                            )
                            val nearCorner = corners.firstOrNull { (_, corner) ->
                                abs(offset.x - corner.x) <= handleRadiusPx &&
                                    abs(offset.y - corner.y) <= handleRadiusPx
                            }
                            dragMode = when {
                                nearCorner != null -> nearCorner.first
                                selection.contains(offset) -> DragMode.MOVE
                                else -> DragMode.NEW
                            }
                            dragAnchor = offset
                            if (dragMode == DragMode.NEW) {
                                selection = Rect(offset, offset)
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val pos = change.position
                            selection = clampRect(
                                when (dragMode) {
                                    DragMode.NEW -> Rect(
                                        left = min(dragAnchor.x, pos.x),
                                        top = min(dragAnchor.y, pos.y),
                                        right = max(dragAnchor.x, pos.x),
                                        bottom = max(dragAnchor.y, pos.y),
                                    )
                                    DragMode.MOVE -> selection.translate(dragAmount)
                                    DragMode.TOP_LEFT -> Rect(
                                        pos.x, pos.y, selection.right, selection.bottom,
                                    )
                                    DragMode.TOP_RIGHT -> Rect(
                                        selection.left, pos.y, pos.x, selection.bottom,
                                    )
                                    DragMode.BOTTOM_LEFT -> Rect(
                                        pos.x, selection.top, selection.right, pos.y,
                                    )
                                    DragMode.BOTTOM_RIGHT -> Rect(
                                        selection.left, selection.top, pos.x, pos.y,
                                    )
                                },
                            )
                        },
                    )
                },
        ) {
            val dim = Color.Black.copy(alpha = 0.55f)
            // Dim everything outside the selection.
            drawRect(dim, Offset.Zero, Size(size.width, selection.top))
            drawRect(dim, Offset(0f, selection.bottom), Size(size.width, size.height - selection.bottom))
            drawRect(dim, Offset(0f, selection.top), Size(selection.left, selection.height))
            drawRect(
                dim,
                Offset(selection.right, selection.top),
                Size(size.width - selection.right, selection.height),
            )
            // Selection border + corner handles.
            drawRect(
                color = Sunny,
                topLeft = selection.topLeft,
                size = selection.size,
                style = Stroke(width = 5f),
            )
            val corners = listOf(
                selection.topLeft, selection.topRight,
                selection.bottomLeft, selection.bottomRight,
            )
            val pop = 0.4f + 0.6f * handlePop
            for (corner in corners) {
                drawCircle(color = Cream, radius = 17f * pop, center = corner)
                drawCircle(
                    color = Ink,
                    radius = 17f * pop,
                    center = corner,
                    style = Stroke(width = 4f),
                )
                drawCircle(color = Coral, radius = 6f * pop, center = corner)
            }
        }

        AnimatedVisibility(
            visible = entered,
            enter = fadeIn(tween(260)) + slideInVertically(tween(300)) { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Text(
                text = "Drag to select the meme",
                color = Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(top = 36.dp)
                    .background(Sunny, RoundedCornerShape(50))
                    .border(2.dp, Ink, RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }

        AnimatedVisibility(
            visible = entered,
            enter = fadeIn(tween(280)) + slideInVertically(tween(320)) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 26.dp)
                .background(Cream, RoundedCornerShape(22.dp))
                .border(2.dp, Ink, RoundedCornerShape(22.dp))
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarButton("Copy", Teal.copy(alpha = 0.35f)) {
                onAction(cropBitmap(), SelectionActivity.Action.COPY)
            }
            ToolbarButton("Share", Sunny) {
                onAction(cropBitmap(), SelectionActivity.Action.SHARE)
            }
            ToolbarButton("Save", Coral.copy(alpha = 0.30f)) {
                onAction(cropBitmap(), SelectionActivity.Action.SAVE)
            }
            ToolbarButton("Cancel", Color.White) { onCancel() }
        }
        }
    }
}

@Composable
private fun ToolbarButton(label: String, background: Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(120),
        label = "toolbarPress",
    )
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(background, RoundedCornerShape(14.dp))
            .border(2.dp, Ink, RoundedCornerShape(14.dp))
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
