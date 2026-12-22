package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in ApprovalsPreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class ApprovalsScreenshotTest {
    @Test
    @Config(qualifiers = "w402dp-h1400dp-xhdpi")
    fun list() = captureRoboImage("screenshots/Approvals_list.png") { ApprovalsListPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun listWide() = captureRoboImage("screenshots/Approvals_listWide.png") { ApprovalsListWidePreview() }

    @Test
    fun twoCurrencies() =
        captureRoboImage(
            "screenshots/Approvals_twoCurrencies.png",
        ) { ApprovalsTwoCurrenciesPreview() }

    @Test
    fun empty() = captureRoboImage("screenshots/Approvals_empty.png") { ApprovalsEmptyPreview() }

    @Test
    fun noMatch() = captureRoboImage("screenshots/Approvals_noMatch.png") { ApprovalsNoMatchPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun focus() = captureRoboImage("screenshots/Approvals_focus.png") { ApprovalsFocusPreview() }

    @Test
    fun alreadyPaid() = captureRoboImage("screenshots/Approvals_alreadyPaid.png") { ApprovalsAlreadyPaidPreview() }

    @Test
    fun confirmed() = captureRoboImage("screenshots/Approvals_confirmed.png") { ApprovalsConfirmedPreview() }

    @Test
    fun error() = captureRoboImage("screenshots/Approvals_error.png") { ApprovalsErrorPreview() }

    @Test
    fun loading() = captureRoboImage("screenshots/Approvals_loading.png") { ApprovalsLoadingPreview() }
}
