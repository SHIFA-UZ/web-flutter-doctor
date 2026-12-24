package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in RefundPreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class RefundScreenshotTest {
    @Test
    fun full() = captureRoboImage("screenshots/Refund_full.png") { RefundFullPreview() }

    @Test
    fun partial() = captureRoboImage("screenshots/Refund_partial.png") { RefundPartialPreview() }

    @Test
    fun errors() = captureRoboImage("screenshots/Refund_errors.png") { RefundErrorsPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun wide() = captureRoboImage("screenshots/Refund_wide.png") { RefundWidePreview() }
}
