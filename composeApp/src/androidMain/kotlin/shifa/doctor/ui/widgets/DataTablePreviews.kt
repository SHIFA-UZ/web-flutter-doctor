package shifa.doctor.ui.widgets

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import shifa.doctor.ui.theme.Gallery
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaTextStyles

// DataTable (WEB-07) with DOC-2's additive sort header and selected row, and with its defaults.
private val rows = listOf("#PAY-1042" to "300 000 UZS", "#PAY-1041" to "150 000 UZS", "#PAY-1040" to "20.00 USD")

@Composable
private fun Table(sortable: Boolean) =
    DataTable(
        listOf(
            TableColumn("ID", sortKey = "ref".takeIf { sortable }, sortLabel = "Sort by ID"),
            TableColumn("Amount", sortKey = "amount".takeIf { sortable }, sortLabel = "Sort by Amount"),
        ),
        rows,
        onRowClick = {},
        sort = TableSort("amount", descending = true).takeIf { sortable },
        onSort = { _: String -> }.takeIf { sortable },
        selected = { sortable && it.first == "#PAY-1041" },
    ) { row, column ->
        Text(
            if (column == 0) row.first else row.second,
            style = ShifaTextStyles.tableCell(),
            color = ShifaColors.Text.Primary,
        )
    }

@Preview(widthDp = 402)
@Composable
internal fun DataTableSortablePreview() = Gallery { Table(sortable = true) }

@Preview(widthDp = 402)
@Composable
internal fun DataTablePlainPreview() = Gallery { Table(sortable = false) }
