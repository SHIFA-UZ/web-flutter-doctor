package shifa.doctor.ui.widgets

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shifa.doctor.registerComposeHost
import shifa.doctor.ui.theme.PreviewTheme

// A finger still pulls the list to refresh now that the pull is touch-only (FIN-D5c). The wheel case (a mouse never
// starts a pull) needs a browser: Robolectric's mouse input does not reproduce it.
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PullToRefreshBoxTest {
    @Before
    fun registerHost() = registerComposeHost()

    @Test
    fun `a touch pull past the top refreshes`() {
        var refreshed = false
        runComposeUiTest {
            setContent {
                PreviewTheme {
                    ShifaPullToRefreshBox(false, { refreshed = true }, Modifier.fillMaxSize()) {
                        LazyColumn(Modifier.fillMaxSize().testTag("list")) { items(50) { Text("Row $it") } }
                    }
                }
            }
            val list = onNodeWithTag("list")
            list.performTouchInput { down(center) }
            // The pull turns on with the next frame after the finger lands; on a device the list's first scroll comes
            // after the touch slop, frames later. Injected events have no frames between them, hence the wait.
            waitForIdle()
            list.performTouchInput {
                repeat(20) { moveBy(Offset(0f, 60f)) }
                up()
            }
            waitForIdle()
        }
        assertThat(refreshed).isTrue()
    }
}
