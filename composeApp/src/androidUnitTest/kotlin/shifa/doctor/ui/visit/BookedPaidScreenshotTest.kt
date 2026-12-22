package shifa.doctor.ui.visit

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class BookedPaidScreenshotTest {
    @Test
    fun bookedPaid() = captureRoboImage("screenshots/Visit_bookedPaid.png") { VisitBookedPaidPreview() }
}
