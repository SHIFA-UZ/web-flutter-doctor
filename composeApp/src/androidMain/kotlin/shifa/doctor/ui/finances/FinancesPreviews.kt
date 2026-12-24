package shifa.doctor.ui.finances

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.data.model.MyClinic
import shifa.doctor.ui.theme.PreviewTheme
import shifa.doctor.ui.widgets.LocalWideLayout

// The Finances page's frame (DOC-2). The tab bodies are empty on purpose: each tab has its own previews, so these
// images never change when a tab is built.
private val clinic = MyClinic(1, "Shifa Demo Clinic", "Asia/Tashkent", "UZS", canAccessFinances = true)

@Composable
private fun Page(state: FinancesUiState) = FinancesScreenContent(state, {}, {}, {}) { Box(Modifier.fillMaxSize()) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun FinancesNoAccessPreview() = PreviewTheme { Page(FinancesUiState(known = true)) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun FinancesLoadingPreview() = PreviewTheme { Page(FinancesUiState()) }

@Preview(widthDp = 402, heightDp = 874)
@Composable
internal fun FinancesTabsPreview() =
    PreviewTheme { Page(FinancesUiState(known = true, clinic = clinic, approvalsCount = 4, tabReady = true)) }

@Preview(widthDp = 1440, heightDp = 960)
@Composable
internal fun FinancesTabsWidePreview() =
    PreviewTheme {
        CompositionLocalProvider(LocalWideLayout provides true) {
            Page(
                FinancesUiState(
                    known = true,
                    clinic = clinic,
                    tab = FinancesTab.History,
                    approvalsCount = 4,
                    tabReady = true,
                ),
            )
        }
    }
