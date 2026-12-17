package com.lottogroup.app649.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.lottogroup.app649.domain.DrawParser
import com.lottogroup.app649.domain.Lotteries
import com.lottogroup.app649.domain.Lottery
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * "Scan from photo": takes a photo or picks one, reads the text on the device with ML Kit,
 * and hands the parsed draw to [onResult]. The image is never uploaded or saved: a camera
 * photo goes to a temporary file in the app's cache that is deleted as soon as it's read.
 */
@Composable
fun PhotoScanCard(lottery: Lottery = Lotteries.L649, onResult: (DrawParser.Result) -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<String?>(null) }

    InfoCard {
        Text("Scan from photo", fontWeight = FontWeight.SemiBold)
        Muted("Take or choose a photo of the draw results. The text is read on this phone and the photo isn't uploaded or kept.")
        PhotoButtons { uri ->
            status = "Reading the photo…"
            try {
                val r = DrawParser.parse(recognizeText(context, uri), lottery)
                status = if (r.found == 0) "No draw details found in that photo. Try a sharper, closer photo, or enter the numbers by hand."
                else "Filled in ${r.found} of ${r.total} details from the photo. Check them against the photo before saving."
                if (r.found > 0) onResult(r)
            } catch (e: Exception) {
                status = "Couldn't read the photo (${e.message ?: "unknown error"}). You can enter the numbers by hand."
            }
        }
        status?.let { Muted(it) }
    }
}

/**
 * "Take photo" / "Choose photo" buttons. [onPhoto] gets the photo to read; a camera photo is a
 * temporary file that is deleted as soon as [onPhoto] returns.
 */
@Composable
fun PhotoButtons(onPhoto: suspend (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    // Saved, because Android may restart the app while the camera is open.
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }

    fun read(uri: Uri, tempFile: File?) {
        reading = true
        scope.launch {
            try { onPhoto(uri) } finally {
                tempFile?.delete()
                reading = false
            }
        }
    }

    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val f = pendingPath?.let(::File)
        pendingPath = null
        if (saved && f != null) read(FileProvider.getUriForFile(context, "${context.packageName}.scans", f), f)
        else f?.delete()
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) read(uri, null)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !reading, onClick = {
            val dir = File(context.cacheDir, "scans").apply { mkdirs() }
            val f = File.createTempFile("photo_", ".jpg", dir)
            pendingPath = f.path
            takePhoto.launch(FileProvider.getUriForFile(context, "${context.packageName}.scans", f))
        }) { Text("Take photo") }
        OutlinedButton(enabled = !reading, onClick = {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }) { Text("Choose photo") }
    }
}

/** All text in a photo, read on the phone with ML Kit. */
suspend fun recognizeText(context: Context, uri: Uri): String {
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        val image = InputImage.fromFilePath(context, uri)
        val lines = recognizer.process(image).await().textBlocks.flatMap { it.lines }
        return readingOrder(lines.map { l -> Triple(l.text, l.boundingBox?.centerY() ?: 0, l.boundingBox?.left ?: 0) to (l.boundingBox?.height() ?: 0) })
    } finally {
        recognizer.close()
    }
}

/**
 * ML Kit doesn't return text blocks top to bottom, so a browser toolbar ("+ 15") can come out after
 * the draw date. Put lines into reading order: rows by vertical position, left to right within a row.
 * Each item is (text, centerY, left) to line height.
 */
internal fun readingOrder(lines: List<Pair<Triple<String, Int, Int>, Int>>): String {
    val sorted = lines.sortedBy { it.first.second }
    val rows = mutableListOf<MutableList<Pair<Triple<String, Int, Int>, Int>>>()
    for (l in sorted) {
        val row = rows.lastOrNull()
        val tol = maxOf(8, (l.second * 0.6).toInt())
        if (row != null && kotlin.math.abs(row.first().first.second - l.first.second) <= tol) row += l else rows += mutableListOf(l)
    }
    return rows.joinToString("\n") { row -> row.sortedBy { it.first.third }.joinToString(" ") { it.first.first } }
}
