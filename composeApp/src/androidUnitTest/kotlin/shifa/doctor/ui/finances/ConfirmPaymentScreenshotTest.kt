package shifa.doctor.ui.finances

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// One image per preview in ConfirmPaymentPreviews.kt.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w402dp-h874dp-xhdpi")
class ConfirmPaymentScreenshotTest {
    @Test
    fun sheet() = captureRoboImage("screenshots/ConfirmPayment_sheet.png") { ConfirmPaymentSheetPreview() }

    // A 390 phone in Russian: the method chips wrap, "Банковский перевод" is whole (D2).
    @Test
    @Config(qualifiers = "ru-w390dp-h874dp-xhdpi")
    fun sheetRu() = captureRoboImage("screenshots/ConfirmPayment_sheetRu.png") { ConfirmPaymentSheetPreview() }

    @Test
    fun errors() = captureRoboImage("screenshots/ConfirmPayment_errors.png") { ConfirmPaymentErrorsPreview() }

    @Test
    fun adjusted() = captureRoboImage("screenshots/ConfirmPayment_adjusted.png") { ConfirmPaymentAdjustedPreview() }

    @Test
    fun receipt() = captureRoboImage("screenshots/ConfirmPayment_receipt.png") { ConfirmPaymentReceiptPreview() }

    @Test
    fun unsure() = captureRoboImage("screenshots/ConfirmPayment_unsure.png") { ConfirmPaymentUnsurePreview() }

    @Test
    @Config(qualifiers = "w1440dp-h960dp-mdpi")
    fun wide() = captureRoboImage("screenshots/ConfirmPayment_wide.png") { ConfirmPaymentWidePreview() }

    // Russian in the centred dialog's half-width button: "Подтвердить 300 000 UZS" on two lines, never cut.
    @Test
    @Config(qualifiers = "ru-w1440dp-h960dp-mdpi")
    fun wideRu() = captureRoboImage("screenshots/ConfirmPayment_wideRu.png") { ConfirmPaymentWidePreview() }

    @Test
    fun notCollected() = captureRoboImage("screenshots/NotCollected_sheet.png") { NotCollectedSheetPreview() }
}
