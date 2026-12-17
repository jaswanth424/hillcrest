package com.lottogroup.app649.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lottogroup.app649.domain.DrawCsv
import com.lottogroup.app649.domain.Lottery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ImportPlan(
    val fileName: String,
    val toAdd: List<DrawCsv.Draw>,
    val alreadySaved: Int,
    val errors: List<DrawCsv.Problem>,
)

/** Admin's "Import CSV" on the winning numbers page. The file is read on the phone; only the draws are saved. */
@Composable
fun CsvImportCard(vm: AppViewModel, lottery: Lottery) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = null
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readNBytesCompat(2 * 1024 * 1024 + 1)
                        if (bytes.size > 2 * 1024 * 1024) null else String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            if (text == null) { message = "Couldn't read that file (it must be a CSV under 2 MB)."; return@launch }
            val r = DrawCsv.parse(text, lottery)
            if (r.draws.isEmpty() && r.errors.isEmpty()) { message = "That file has no draws in it."; return@launch }
            val (toAdd, saved) = DrawCsv.splitNew(r.draws, vm.winningDates(lottery))
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "file"
            plan = ImportPlan(name, toAdd, saved.size, r.errors)
        }
    }

    InfoCard {
        val p = plan
        if (p == null) {
            Text("Import ${lottery.name} draws from a CSV file", style = MaterialTheme.typography.titleMedium)
            val example = if (lottery.goldBall) "2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687"
                else "2026-12-11,03,09,17,25,31,44,50,12,8013687"
            Muted("Add many past draws at once. One draw per line: ${DrawCsv.columns(lottery)}, for example $example. Draws already saved are skipped.")
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { pick.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }) { Text("Import CSV") }
        } else {
            Text("Import ${p.fileName} (${lottery.name})", style = MaterialTheme.typography.titleMedium)
            val dates = p.toAdd.map { it.drawDate }.sorted()
            Text(
                "${p.toAdd.size} new draw${if (p.toAdd.size == 1) "" else "s"} to add" +
                    (if (dates.isNotEmpty()) " (${dates.first()} to ${dates.last()})" else ""),
                fontWeight = FontWeight.SemiBold,
            )
            Muted("${p.alreadySaved} already saved — skipped")
            Muted("${p.errors.size} line${if (p.errors.size == 1) "" else "s"} with problems — skipped")
            p.errors.take(20).forEach { Text("Line ${it.line}: ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (p.errors.size > 20) Text("…and ${p.errors.size - 20} more", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = p.toAdd.isNotEmpty() && !vm.busy, onClick = { vm.importWinning(p.toAdd, lottery) { plan = null } }) {
                    Text("Import ${p.toAdd.size} draw${if (p.toAdd.size == 1) "" else "s"}")
                }
                OutlinedButton(onClick = { plan = null }) { Text("Cancel") }
            }
        }
    }
}

/** Reads at most [max] bytes (InputStream.readNBytes needs API 33). */
private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max) {
        val n = read(buf, 0, minOf(buf.size, max - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
