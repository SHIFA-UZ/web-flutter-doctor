package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in HistoryPreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class HistoryScreenshotTest {
    @Test
    @Config(qualifiers = "w402dp-h1200dp-xhdpi")
    fun list() = captureRoboImage("screenshots/History_list.png") { HistoryListPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun listWide() = captureRoboImage("screenshots/History_listWide.png") { HistoryListWidePreview() }

    // Russian is the longest language: the status badges ("Оплата подтверждена") must stay whole.
    @Test
    @Config(qualifiers = "ru-w1440dp-h960dp-mdpi")
    fun listWideRu() = captureRoboImage("screenshots/History_listWideRu.png") { HistoryListWidePreview() }

    // 840: the room in a 1100 window beside the sidebar. Below 1100 the rows are cards.
    @Test
    @Config(qualifiers = "w840dp-h960dp-mdpi")
    fun listMid() = captureRoboImage("screenshots/History_listMid.png") { HistoryListWidePreview() }

    // The cards' filters: the search alone, the dropdowns in pairs, every Russian value whole (D1).
    @Test
    @Config(qualifiers = "ru-w840dp-h960dp-mdpi")
    fun listMidRu() = captureRoboImage("screenshots/History_listMidRu.png") { HistoryListWidePreview() }

    @Test
    fun none() = captureRoboImage("screenshots/History_none.png") { HistoryNonePreview() }

    @Test
    fun noMatch() = captureRoboImage("screenshots/History_noMatch.png") { HistoryNoMatchPreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun focus() = captureRoboImage("screenshots/History_focus.png") { HistoryFocusPreview() }

    @Test
    @Config(qualifiers = "w402dp-h1200dp-xhdpi")
    fun twoCurrencies() = captureRoboImage("screenshots/History_twoCurrencies.png") { HistoryTwoCurrenciesPreview() }

    @Test
    fun error() = captureRoboImage("screenshots/History_error.png") { HistoryErrorPreview() }

    @Test
    fun loading() = captureRoboImage("screenshots/History_loading.png") { HistoryLoadingPreview() }
}
