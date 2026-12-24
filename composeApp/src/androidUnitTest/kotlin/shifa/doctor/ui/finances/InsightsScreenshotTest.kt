package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in InsightsPreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class InsightsScreenshotTest {
    @Test
    @Config(qualifiers = "w402dp-h2600dp-xhdpi")
    fun phone() = captureRoboImage("screenshots/Insights_phone.png") { InsightsPhonePreview() }

    @Test
    @Config(qualifiers = "w1440dp-h1600dp-mdpi")
    fun wide() = captureRoboImage("screenshots/Insights_wide.png") { InsightsWidePreview() }

    @Test
    @Config(qualifiers = "w402dp-h1000dp-xhdpi")
    fun otherCurrencies() =
        captureRoboImage("screenshots/Insights_otherCurrencies.png") {
            InsightsOtherCurrenciesPreview()
        }

    @Test
    @Config(qualifiers = "w402dp-h1400dp-xhdpi")
    fun empty() = captureRoboImage("screenshots/Insights_empty.png") { InsightsEmptyPreview() }

    @Test
    fun loading() = captureRoboImage("screenshots/Insights_loading.png") { InsightsLoadingPreview() }

    @Test
    fun error() = captureRoboImage("screenshots/Insights_error.png") { InsightsErrorPreview() }
}
