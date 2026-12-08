package cn.byr.bbs.byrclient

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.unit.dp
import kotlin.math.abs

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
private val SwipeCommitDistance = 56.dp
internal val DetailEdgeSwipeBand = 36.dp
private const val HorizontalDominance = 1.2f

/**
 * Clipped, opaque host container for navigation content. Individual push/pop
 * slide transitions are driven directly by NavHost so incoming and outgoing
 * pages glide smoothly in parallax without fading.
 */
@Composable
internal fun NavigationFrame(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background)) {
        content()
    }
}

/**
 * Swipes a forum page sideways: [onLeft] when the finger travels left,
 * [onRight] when it travels right. With [edgeOnly] a left swipe must start in
 * the rightmost [DetailEdgeSwipeBand] and a right swipe in the leftmost band,
 * so reading gestures in the body stay untouched.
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
                    if (event.changes.size != 1) break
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
