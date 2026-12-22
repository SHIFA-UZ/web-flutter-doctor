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
class BookingServiceScreenshotTest {
    @Test
    fun service() = captureRoboImage("screenshots/Calendar_bookingService.png") { BookingServicePreview() }

    @Test
    fun serviceFree() = captureRoboImage("screenshots/Calendar_bookingServiceFree.png") { BookingServiceFreePreview() }

    @Test
    fun servicePicker() =
        captureRoboImage("screenshots/Calendar_bookingServicePicker.png") { BookingServicePickerPreview() }
}
