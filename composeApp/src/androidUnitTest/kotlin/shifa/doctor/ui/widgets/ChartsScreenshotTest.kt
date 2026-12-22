package shifa.doctor.ui.widgets

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in ChartPreviews.kt; record with :composeApp:recordRoborazziDebug.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h1600dp-xhdpi")
class ChartsScreenshotTest {
    @Test
    fun bar() = captureRoboImage("screenshots/Charts_bar.png") { BarChartPreview() }

    @Test
    fun stackedBar() = captureRoboImage("screenshots/Charts_stackedBar.png") { StackedBarChartPreview() }

    @Test
    fun barList() = captureRoboImage("screenshots/Charts_barList.png") { BarListPreview() }

    @Test
    fun donut() = captureRoboImage("screenshots/Charts_donut.png") { DonutPreview() }

    @Test
    fun heatMap() = captureRoboImage("screenshots/Charts_heatMap.png") { HeatMapPreview() }

    @Test
    fun empty() = captureRoboImage("screenshots/Charts_empty.png") { ChartsEmptyPreview() }
}
