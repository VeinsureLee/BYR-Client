package cn.byr.bbs.byrclient

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Clean custom vector robot icon used for left-swipe actions and AI empty states. */
@Composable
internal fun AiRobotIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.085f).coerceAtLeast(1.8f)

        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.14f),
            end = Offset(w * 0.50f, h * 0.28f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = tint,
            radius = w * 0.065f,
            center = Offset(w * 0.50f, h * 0.12f),
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.10f, h * 0.50f),
            end = Offset(w * 0.17f, h * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.83f, h * 0.50f),
            end = Offset(w * 0.90f, h * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.17f, h * 0.28f),
            size = Size(w * 0.66f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = stroke),
        )
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.38f, h * 0.52f))
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.62f, h * 0.52f))
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.70f),
            end = Offset(w * 0.62f, h * 0.70f),
            strokeWidth = stroke * 0.9f,
            cap = StrokeCap.Round,
        )
    }
}

private val SwipeAskAiRevealWidth = 84.dp

/**
 * Shared jitter-free left-swipe reveal container used by both thread floors and
 * other users' profile headers. Dragging left reveals a theme-colored AI robot
 * action tile while keeping the outermost [DetailEdgeSwipeBand] (~36dp) free for
 * detail edge-swipe-back.
 */
@Composable
internal fun SwipeToAskAiBox(
    itemKey: String,
    enabled: Boolean,
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    askTag: String,
    onAskAi: () -> Unit,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
    horizontalEdgeInset: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val density = LocalDensity.current
    val revealPx = with(density) { SwipeAskAiRevealWidth.toPx() }
    val edgePx = with(density) { (DetailEdgeSwipeBand - horizontalEdgeInset).coerceAtLeast(0.dp).toPx() }
    val dragOffset = remember(itemKey) { mutableFloatStateOf(if (isOpen) -revealPx else 0f) }
    var settleJob by remember(itemKey) { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val currentOpen = rememberUpdatedState(isOpen)
    val currentOnOpenChange = rememberUpdatedState(onOpenChange)
    val extendedColors = LocalForumColors.current

    fun animateOffsetTo(target: Float, durationMs: Int = 180) {
        settleJob?.cancel()
        val from = dragOffset.floatValue
        if (abs(from - target) < 0.5f) {
            dragOffset.floatValue = target
            return
        }
        settleJob = scope.launch {
            animate(
                initialValue = from,
                targetValue = target,
                animationSpec = tween(durationMs, easing = FastOutSlowInEasing),
            ) { value, _ ->
                dragOffset.floatValue = value
            }
        }
    }

    LaunchedEffect(isOpen, revealPx) {
        val target = if (isOpen) -revealPx else 0f
        if (abs(dragOffset.floatValue - target) >= 0.5f) {
            animateOffsetTo(target)
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .clipToBounds()
            .pointerInput(itemKey, revealPx, edgePx) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val wasOpen = currentOpen.value
                    if (!wasOpen && (down.position.x >= size.width - edgePx || down.position.x <= edgePx)) {
                        return@awaitEachGesture
                    }
                    val pressedOnAction = wasOpen && down.position.x >= size.width - revealPx
                    var claimed = false
                    var last = down.position
                    var travelX = 0f
                    var travelY = 0f
                    var claimX = 0f
                    var startOffset = dragOffset.floatValue
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        if (event.changes.size != 1) break
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (claimed) change.consume()
                            break
                        }
                        if (!claimed && change.isConsumed) break
                        val delta = change.position - last
                        last = change.position
                        travelX += delta.x
                        travelY += delta.y
                        if (!claimed) {
                            if (abs(travelX) > slop || abs(travelY) > slop) {
                                val horizontal = abs(travelX) > abs(travelY) * 1.25f
                                val validDirection = if (wasOpen) travelX != 0f else travelX < 0f
                                if (!horizontal || !validDirection) break
                                claimed = true
                                settleJob?.cancel()
                                startOffset = dragOffset.floatValue
                                claimX = travelX
                            }
                        }
                        if (claimed) {
                            change.consume()
                            dragOffset.floatValue = (startOffset + (travelX - claimX)).coerceIn(-revealPx, 0f)
                        }
                    }
                    if (claimed) {
                        val cur = dragOffset.floatValue
                        val shouldOpen = if (wasOpen) cur <= -revealPx * 0.65f else cur <= -revealPx * 0.32f
                        currentOnOpenChange.value(shouldOpen)
                        animateOffsetTo(if (shouldOpen) -revealPx else 0f)
                    } else if (wasOpen && !pressedOnAction && abs(travelX) <= slop && abs(travelY) <= slop) {
                        currentOnOpenChange.value(false)
                        animateOffsetTo(0f, 160)
                    }
                }
            },
    ) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Column(
                modifier = Modifier
                    .width(SwipeAskAiRevealWidth)
                    .fillMaxHeight()
                    .background(extendedColors.aiActionContainer)
                    .semantics {
                        role = Role.Button
                        contentDescription = "问 AI"
                    }
                    .testTag(askTag)
                    .clickable(enabled = isOpen, onClick = onAskAi)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                AiRobotIcon(tint = extendedColors.onAiActionContainer, size = 26.dp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "问 AI",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = extendedColors.onAiActionContainer,
                    maxLines = 1,
                )
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = dragOffset.floatValue },
        ) {
            content()
        }
    }
}
