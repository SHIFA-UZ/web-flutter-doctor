package shifa.doctor.ui.calendar

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class PaymentPanelScreenshotTest {
    @Test
    fun payInClinic() =
        captureRoboImage("screenshots/Calendar_appointmentPanelPayInClinic.png") { PaymentPanelPayInClinicPreview() }

    @Test
    fun paymentConfirmed() =
        captureRoboImage("screenshots/Calendar_appointmentPanelPaymentConfirmed.png") { PaymentPanelConfirmedPreview() }

    @Test
    fun notCollected() =
        captureRoboImage("screenshots/Calendar_appointmentPanelNotCollected.png") { PaymentPanelNotCollectedPreview() }

    @Test
    fun alreadyPaid() =
        captureRoboImage("screenshots/Calendar_appointmentPanelAlreadyPaid.png") { PaymentPanelAlreadyPaidPreview() }
}
