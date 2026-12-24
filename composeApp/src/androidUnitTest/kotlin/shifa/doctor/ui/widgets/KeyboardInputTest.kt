package shifa.doctor.ui.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shifa.doctor.registerComposeHost
import shifa.doctor.ui.theme.PreviewTheme

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class KeyboardInputTest {
    @Before
    fun registerHost() = registerComposeHost()

    @Test
    fun `Tab turns the focus ring on, a pointer press off, and focus alone changes nothing`() =
        runComposeUiTest {
            val first = FocusRequester()
            lateinit var inputMode: InputModeManager

            // Robolectric runs in touch mode, where a button takes no focus; the web with a mouse and keyboard is not.
            fun focusFirst() =
                runOnIdle {
                    inputMode.requestInputMode(InputMode.Keyboard)
                    first.requestFocus()
                }

            setContent {
                inputMode = LocalInputModeManager.current
                PreviewTheme {
                    Column(Modifier.trackKeyboardInput()) {
                        ShifaPrimaryButton("Confirm", {}, Modifier.focusRequester(first))
                        ShifaPrimaryButton("Cancel", {})
                    }
                }
            }
            onNodeWithText("Cancel").performMouseInput { click() }
            assertThat(keyboardInput).isFalse()
            focusFirst()
            onNodeWithText("Confirm").assertIsFocused()
            assertThat(keyboardInput).isFalse() // focus handed back after a mouse flow: no ring
            onNodeWithText("Confirm").performKeyInput { pressKey(Key.Tab) }
            assertThat(keyboardInput).isTrue()
            onNodeWithText("Cancel").performMouseInput { click() }
            assertThat(keyboardInput).isFalse()
        }
}
