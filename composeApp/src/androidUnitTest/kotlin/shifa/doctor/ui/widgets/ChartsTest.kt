package shifa.doctor.ui.widgets

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shifa.doctor.registerComposeHost
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.theme.ShifaColors

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChartsTest {
    @Before
    fun registerHost() = registerComposeHost()

    @Test
    fun `a tap on a bar selects its group`() =
        runComposeUiTest {
            val picked = mutableListOf<Int>()
            setContent {
                PreviewTheme {
                    ShifaBarChart(
                        listOf(ChartSeries("In app", ShifaColors.Chart.Series1)),
                        listOf("a", "b", "c", "d").map { BarGroup(it, listOf(100)) },
                        "Collected",
                        onSelect = { picked += it },
                    )
                }
            }
            onNodeWithContentDescription("Collected").performTouchInput {
                click(Offset(width - 1f, centerY))
                click(Offset(width * 0.6f, centerY))
            }
            assertThat(picked).containsExactly(3, 2).inOrder()
        }

    @Test
    fun `bar fractions are relative to the tallest stack`() {
        val fractions = barFractions(listOf(BarGroup("a", listOf(100, 300)), BarGroup("b", listOf(200, 0))))

        assertThat(fractions).containsExactly(listOf(0.25f, 0.75f), listOf(0.5f, 0f)).inOrder()
    }

    @Test
    fun `an all-zero chart draws nothing and does not divide by zero`() {
        assertThat(barFractions(listOf(BarGroup("a", listOf(0, 0)), BarGroup("b", listOf(0)))))
            .containsExactly(listOf(0f, 0f), listOf(0f))
            .inOrder()
        assertThat(barFractions(emptyList())).isEmpty()
        assertThat(donutSweeps(listOf(0, 0))).containsExactly(0f, 0f)
        assertThat(heatAlpha(0, 0)).isEqualTo(0f)
    }

    @Test
    fun `a bar row without parts has no fractions`() {
        val fractions = barFractions(listOf(BarGroup("Consultation", listOf(50, 50)), BarGroup("Other", emptyList())))

        assertThat(fractions[0]).containsExactly(0.5f, 0.5f).inOrder()
        assertThat(fractions[1]).isEmpty()
    }

    @Test
    fun `donut sweeps add up to 360 and skip zero slices`() {
        val sweeps = donutSweeps(listOf(300, 0, 100))

        assertThat(sweeps).containsExactly(270f, 0f, 90f).inOrder()
        assertThat(sweeps.sum()).isWithin(0.001f).of(360f)
    }

    @Test
    fun `heat alpha is 0 for no visits and 1 for the busiest cell`() {
        assertThat(heatAlpha(0, 8)).isEqualTo(0f)
        assertThat(heatAlpha(8, 8)).isWithin(0.0001f).of(1f)
        assertThat(heatAlpha(4, 8)).isWithin(0.0001f).of(0.56f)
    }
}
