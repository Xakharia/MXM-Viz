package com.example

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import kotlin.math.abs

/**
 * Deterministic replacement for Compose UI test's [performScrollTo] when
 * `mainClock.autoAdvance == false`.
 *
 * Compose's `SemanticsActions.ScrollBy` runs `SuspendAnimationKt.animate(...)` over
 * `withFrameNanos`, which deadlocks inside `performScrollTo()`'s internal loop if the test clock
 * never advances. Conversely, setting `autoAdvance = true` deadlocks `waitForIdle()` when
 * composables run continuous `withFrameNanos` loops (live previews / 3D tilt). This helper pumps
 * `mainClock` frames explicitly across bounded steps until the target node is within its
 * scrollable ancestor bounds.
 */
internal fun SemanticsNodeInteraction.scrollToWithClock(
    rule: ComposeContentTestRule
): SemanticsNodeInteraction {
    rule.waitForIdle()
    for (attempt in 0 until 12) {
        val node = fetchSemanticsNode("scrollToWithClock failed to find node")
        val scrollAncestors = collectScrollableAncestors(node)
        if (scrollAncestors.isEmpty()) break

        var scrolledAny = false
        for (scrollable in scrollAncestors) {
            val vp = scrollable.boundsInRoot
            val vpLeft = if (vp.width > 1f) vp.left else scrollable.positionInRoot.x
            val vpTop = if (vp.height > 1f) vp.top else scrollable.positionInRoot.y
            val vpRight = if (vp.width > 1f) vp.right else scrollable.positionInRoot.x + scrollable.size.width
            val vpBottom = if (vp.height > 1f) vp.bottom else scrollable.positionInRoot.y + scrollable.size.height

            val nodeLeft = node.positionInRoot.x
            val nodeTop = node.positionInRoot.y
            val nodeRight = nodeLeft + node.size.width
            val nodeBottom = nodeTop + node.size.height

            val vRange = scrollable.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            val hRange = scrollable.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)

            val margin = 36f
            var dx = 0f
            if (hRange != null && vpRight > vpLeft) {
                val rawDx = when {
                    nodeRight > vpRight - margin && nodeLeft > vpLeft + margin ->
                        (nodeRight - (vpRight - margin)).coerceAtLeast(1f)
                    nodeLeft < vpLeft + margin && nodeRight < vpRight - margin ->
                        (nodeLeft - (vpLeft + margin)).coerceAtMost(-1f)
                    else -> 0f
                }
                dx = if (hRange.reverseScrolling) -rawDx else rawDx
            }

            var dy = 0f
            if (vRange != null && vpBottom > vpTop) {
                val rawDy = when {
                    nodeBottom > vpBottom - margin && nodeTop > vpTop + margin ->
                        (nodeBottom - (vpBottom - margin)).coerceAtLeast(1f)
                    nodeTop < vpTop + margin && nodeBottom < vpBottom - margin ->
                        (nodeTop - (vpTop + margin)).coerceAtMost(-1f)
                    else -> 0f
                }
                dy = if (vRange.reverseScrolling) -rawDy else rawDy
            }

            if (abs(dx) > 1f || abs(dy) > 1f) {
                val action = scrollable.config.getOrNull(SemanticsActions.ScrollBy)?.action
                if (action != null) {
                    val prevPos = node.positionInRoot
                    rule.runOnUiThread {
                        action.invoke(dx, dy)
                    }
                    repeat(14) {
                        rule.mainClock.advanceTimeBy(32)
                        rule.waitForIdle()
                    }
                    val newPos = runCatching { fetchSemanticsNode().positionInRoot }.getOrNull()
                    if (newPos != null && newPos != prevPos) {
                        scrolledAny = true
                    }
                }
            }
        }

        if (!scrolledAny) break
    }
    return this
}

private fun collectScrollableAncestors(node: SemanticsNode): List<SemanticsNode> {
    val result = mutableListOf<SemanticsNode>()
    var current = node.parent
    while (current != null) {
        if (SemanticsActions.ScrollBy in current.config) {
            result.add(current)
        }
        current = current.parent
    }
    return result
}
