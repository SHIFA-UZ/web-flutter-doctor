package shifa.doctor.ui.widgets

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in DataTablePreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h400dp-xhdpi")
class DataTableScreenshotTest {
    @Test
    fun sortable() = captureRoboImage("screenshots/DataTable_sortable.png") { DataTableSortablePreview() }

    @Test
    fun plain() = captureRoboImage("screenshots/DataTable_plain.png") { DataTablePlainPreview() }
}
