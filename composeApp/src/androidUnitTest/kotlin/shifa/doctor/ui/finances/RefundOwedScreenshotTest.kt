package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// "Refund owed" (refundDue) on a History row, phone and wide, and on the payment detail sheet.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class RefundOwedScreenshotTest {
    @Test
    fun history() = captureRoboImage("screenshots/RefundOwed_history.png") { HistoryRefundOwedPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun historyWide() = captureRoboImage("screenshots/RefundOwed_historyWide.png") { HistoryRefundOwedWidePreview() }

    @Test
    fun detail() = captureRoboImage("screenshots/RefundOwed_detail.png") { PaymentDetailRefundOwedPreview() }

    @Test
    @Config(qualifiers = "w560dp-h960dp-mdpi")
    fun detailWide() =
        captureRoboImage("screenshots/RefundOwed_detailWide.png") { PaymentDetailRefundOwedWidePreview() }
}
