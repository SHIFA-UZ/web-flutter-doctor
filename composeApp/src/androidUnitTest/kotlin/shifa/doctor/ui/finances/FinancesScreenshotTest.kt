package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in FinancesPreviews.kt (the page's frame, with an empty tab body).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class FinancesScreenshotTest {
    @Test
    fun noAccess() = captureRoboImage("screenshots/Finances_noAccess.png") { FinancesNoAccessPreview() }

    @Test
    fun loading() = captureRoboImage("screenshots/Finances_loading.png") { FinancesLoadingPreview() }

    @Test
    fun tabs() = captureRoboImage("screenshots/Finances_tabs.png") { FinancesTabsPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun tabsWide() = captureRoboImage("screenshots/Finances_tabsWide.png") { FinancesTabsWidePreview() }
}
