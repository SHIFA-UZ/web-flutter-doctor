package shifa.doctor.ui.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Material's pull-to-refresh box for a scrolling list, pulled by touch only. Material takes a mouse wheel's or a
 * trackpad's scroll past the top as a pull but lets go only on a fling, which a wheel never sends, so its disc stayed
 * on the web. Here the pull is on only while a finger is down on the box (Material's release on lifting does not
 * need it on); the disc still shows while [isRefreshing].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShifaPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    var touch by remember { mutableStateOf(false) }
    Box(
        modifier
            // Watched on the way down, before the list scrolls; nothing is consumed.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                        touch = changes.any { it.pressed && it.type == PointerType.Touch }
                    }
                }
            }.pullToRefresh(isRefreshing, state, enabled = touch, onRefresh = onRefresh),
    ) {
        content()
        PullToRefreshDefaults.Indicator(state, isRefreshing, Modifier.align(Alignment.TopCenter))
    }
}
