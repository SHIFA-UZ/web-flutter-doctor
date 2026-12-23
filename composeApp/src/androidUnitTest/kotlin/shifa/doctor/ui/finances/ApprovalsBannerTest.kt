package shifa.doctor.ui.finances

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shifa.doctor.generated.resources.Res
import shifa.doctor.generated.resources.financesConfirmedNoRef
import shifa.doctor.registerComposeHost
import shifa.doctor.ui.emailcode.CodeBanner
import shifa.doctor.ui.emailcode.SUCCESS_BANNER_MS
import shifa.doctor.ui.theme.PreviewTheme

// A success banner with "View in History" stays past the 4 s timer; a plain one still leaves (FIN-D5a item 4).
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ApprovalsBannerTest {
    @Before
    fun registerHost() = registerComposeHost()

    private var dismissed = false
    private var opened: String? = null

    private fun banner(
        ref: String?,
        after: ComposeUiTest.() -> Unit = {},
    ) = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            PreviewTheme {
                ApprovalsScreenContent(
                    ApprovalsUiState(
                        zone = null,
                        rows = emptyList(),
                        loading = false,
                        success = CodeBanner(Res.string.financesConfirmedNoRef, error = false, args = listOf("A")),
                        successRef = ref,
                    ),
                    ApprovalsActions(dismissSuccess = { dismissed = true }, openPayment = { opened = it }),
                )
            }
        }
        mainClock.advanceTimeBy(SUCCESS_BANNER_MS * 2)
        after()
    }

    @Test
    fun `a success with View in History stays past the timer and its link opens the payment`() {
        banner("PAY-1") {
            assertThat(dismissed).isFalse()
            onNodeWithText("View in History").performClick()
        }
        assertThat(opened).isEqualTo("PAY-1")
        assertThat(dismissed).isTrue()
    }

    @Test
    fun `a plain success still leaves after the timer`() {
        banner(null)
        assertThat(dismissed).isTrue()
    }
}
