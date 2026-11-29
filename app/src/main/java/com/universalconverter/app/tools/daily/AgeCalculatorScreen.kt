package com.universalconverter.app.tools.daily

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.universalconverter.app.core.model.ToolMode
import com.universalconverter.app.core.ui.ToolScaffold
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

private fun LocalDate.toPickerMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgeCalculatorScreen(onBack: () -> Unit) {
    var from by remember { mutableStateOf<LocalDate?>(null) }
    var to by remember { mutableStateOf(LocalDate.now()) }
    var picking by remember { mutableIntStateOf(0) } // 0 none, 1 from, 2 to

    if (picking != 0) {
        val initial = if (picking == 1) from else to
        val state = rememberDatePickerState(initialSelectedDateMillis = initial?.toPickerMillis())
        DatePickerDialog(
            onDismissRequest = { picking = 0 },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        if (picking == 1) from = d else to = d
                    }
                    picking = 0
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text("Cancel") } }
        ) { DatePicker(state = state) }
    }

    ToolScaffold(title = "Age & Date Difference", mode = ToolMode.OFFLINE, onBack = onBack) {
        OutlinedButton(onClick = { picking = 1 }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.DateRange, contentDescription = null)
            Text("  From / Date of birth: ${from?.format(dateFormat) ?: "Select"}")
        }
        OutlinedButton(onClick = { picking = 2 }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.DateRange, contentDescription = null)
            Text("  To / As on: ${to.format(dateFormat)}")
        }

        val start = from
        val end = to
        if (start != null) {
            if (start.isAfter(end)) {
                Text("The 'From' date must not be after the 'To' date.", color = MaterialTheme.colorScheme.error)
            } else {
                val p = Period.between(start, end)
                val totalDays = ChronoUnit.DAYS.between(start, end)
                val totalMonths = ChronoUnit.MONTHS.between(start, end)

                var next = start.withYear(end.year)
                if (next.isBefore(end)) next = start.withYear(end.year + 1)
                val daysToNext = ChronoUnit.DAYS.between(end, next)

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${p.years} years, ${p.months} months, ${p.days} days",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text("Total months: $totalMonths")
                        Text("Total weeks: ${totalDays / 7} (+${totalDays % 7} days)")
                        Text("Total days: $totalDays")
                        Text(
                            if (daysToNext == 0L) "Today is the anniversary / birthday."
                            else "Next anniversary: ${next.format(dateFormat)} (in $daysToNext days)"
                        )
                    }
                }
            }
        }
    }
}
