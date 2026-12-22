package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in PaymentDetailPreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class PaymentDetailScreenshotTest {
    @Test
    fun app() = captureRoboImage("screenshots/PaymentDetail_app.png") { PaymentDetailAppPreview() }

    @Test
    fun clinic() = captureRoboImage("screenshots/PaymentDetail_clinic.png") { PaymentDetailClinicPreview() }

    @Test
    fun refunded() = captureRoboImage("screenshots/PaymentDetail_refunded.png") { PaymentDetailRefundedPreview() }

    @Test
    fun notFound() = captureRoboImage("screenshots/PaymentDetail_notFound.png") { PaymentDetailNotFoundPreview() }

    @Test
    @Config(qualifiers = "w560dp-h960dp-mdpi")
    fun wide() = captureRoboImage("screenshots/PaymentDetail_wide.png") { PaymentDetailWidePreview() }
}
