package cn.byr.bbs.byrclient

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** How far a newly revealed page starts from, and how long it takes to settle. */
private val EntryShift = 20.dp
private const val EntryMillis = 160

/**
 * The root pager's live offset, in pages: `0.5` means the first and second root
 * pages are each showing half the viewport. Compose draws the pages side by
 * side and translates them at draw time, so the semantics bounds of a page stay
 * at their resting place during a drag; the offset is the honest signal that a
 * half swipe really reveals both pages, and the instrumentation test reads it.
 */
internal val RootPagerOffset = SemanticsPropertyKey<Float>("RootPagerOffset")

/** Horizontal travel that counts as a committed swipe, and the edge band a
 *  back/forward swipe must start from when [forumHorizontalSwipe] is edge-only. */
private val SwipeCommitDistance = 64.dp
internal val DetailEdgeSwipeBand = 36.dp
private const val HorizontalDominance = 1.25f

/**
 * Paints one destination inside a fixed, opaque frame. The frame and the
 * background never move; only the freshly revealed page's content shifts from
 * [direction] * 20dp back to rest. [entryId] changes whenever a new page is
 * revealed, so the same page replayed through the same direction animates
 * again, while ordinary recompositions keep the settled offset.
 *
 * [Animatable] scales its duration by the system animator duration scale, so
 * "remove animations" still switches instantly without reading any setting.
 */
@Composable
internal fun NavigationFrame(
    entryId: String?,
    direction: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val shift = remember(entryId) {
        Animatable(direction * with(density) { EntryShift.toPx() })
    }
    LaunchedEffect(shift) {
        if (shift.value == 0f) return@LaunchedEffect
        shift.animateTo(0f, tween(EntryMillis, easing = FastOutSlowInEasing))
    }
    Box(modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = shift.value }) {
            content()
        }
    }
}

/**
 * Swipes a forum page sideways: [onLeft] when the finger travels left,
 * [onRight] when it travels right. With [edgeOnly] a left swipe must start in
 * the rightmost 44dp and a right swipe in the leftmost 44dp, so reading
 * gestures in the body stay untouched.
 *
 * The gesture is only claimed once the pointer has passed touch slop, moved
 * horizontally by more than 1.25x the vertical travel, and a callback exists
 * for that direction. Until then nothing is consumed: vertical scrolling, text
 * selection and multi-touch all win. A claim consumes the remaining moves and
 * fires once, on lift, when the net travel reaches 64dp.
 */
internal fun Modifier.forumHorizontalSwipe(
    entryId: String?,
    edgeOnly: Boolean,
    onLeft: (() -> Unit)?,
    onRight: (() -> Unit)?,
): Modifier {
    if (onLeft == null && onRight == null) return this
    return this.composed {
        val leftAction = rememberUpdatedState(onLeft)
        val rightAction = rememberUpdatedState(onRight)
        pointerInput(entryId, edgeOnly) {
            val slop = viewConfiguration.touchSlop
            val commit = SwipeCommitDistance.toPx()
            val edge = DetailEdgeSwipeBand.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var claimed = 0 // -1 left, +1 right, 0 not yet claimed
                var last = down.position
                var travelX = 0f
                var travelY = 0f
                var lifted = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    if (event.changes.size != 1) break // second finger: leave it alone
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        lifted = true
                        break
                    }
                    if (claimed == 0 && change.isConsumed) break
                    val delta = change.position - last
                    last = change.position
                    travelX += delta.x
                    travelY += delta.y
                    if (claimed == 0) {
                        if (abs(travelX) > slop || abs(travelY) > slop) {
                            val horizontal = abs(travelX) > abs(travelY) * HorizontalDominance
                            val movingLeft = travelX < 0f
                            val action = if (movingLeft) leftAction.value else rightAction.value
                            val startedAtEdge = !edgeOnly ||
                                if (movingLeft) down.position.x >= size.width - edge
                                else down.position.x <= edge
                            if (!horizontal || action == null || !startedAtEdge) break
                            claimed = if (movingLeft) -1 else 1
                        }
                    }
                    if (claimed != 0) change.consume()
                }
                if (lifted && claimed != 0) {
                    val net = if (claimed < 0) -travelX else travelX
                    if (net >= commit) {
                        (if (claimed < 0) leftAction.value else rightAction.value)?.invoke()
                    }
                }
            }
        }
    }
}
