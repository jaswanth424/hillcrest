package com.lottogroup.app649.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import com.lottogroup.app649.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

val Green = Color(0xFF0B6E4F)
val Gold = Color(0xFFFFC83D)
/** Top bar / court blue, matching the app icon and the court banner. */
val Court = Color(0xFF1D4ED8)

private val colors: ColorScheme = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFE1),
    onPrimaryContainer = Color(0xFF00281A),
    secondary = Color(0xFF8A6A00),
    secondaryContainer = Color(0xFFFFEBB0),
    onSecondaryContainer = Color(0xFF2B2000),
    background = Color(0xFFF7FAF8),
    surface = Color(0xFFF7FAF8),
)

@Composable
fun LottoTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)

fun fmt(ts: Timestamp?): String =
    ts?.toDate()?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(it) } ?: "—"

fun two(n: Int) = n.toString().padStart(2, '0')

@Composable
fun Ball(n: Int, size: Dp = 34.dp, highlight: Boolean = false, muted: Boolean = false) {
    val bg = when {
        muted -> Color(0xFFE3E6E4)
        highlight -> Gold
        else -> Color.White
    }
    Box(
        Modifier
            .size(size)
            .background(bg, CircleShape)
            .border(2.dp, if (muted) Color(0xFFB8BDBA) else Green, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            two(n),
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.4f).sp,
            color = if (muted) Color(0xFF6B716E) else Color(0xFF1A1C1B),
        )
    }
}

@Composable
fun BallRow(numbers: List<Int>, size: Dp = 34.dp, highlight: Boolean = false, muted: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        numbers.sorted().forEach { Ball(it, size, highlight, muted) }
    }
}

/**
 * Grid of the numbers 1..[top] (49 for 6/49, 52 for Lotto Max), 7 per row; the user taps to pick up
 * to [max]. The cells shrink to fit the available width, so the last number is never cut off.
 */
@Composable
fun NumberPickerGrid(selected: Set<Int>, onChange: (Set<Int>) -> Unit, max: Int = 6, top: Int = 49) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        val cell = ((maxWidth - gap * 6) / 7).coerceAtMost(44.dp)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in 0 until (top + 6) / 7) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 1..7) {
                        val n = row * 7 + col
                        if (n > top) continue
                        val on = n in selected
                        Box(
                            Modifier
                                .size(cell)
                                .background(if (on) Gold else Color.White, CircleShape)
                                .border(1.5.dp, if (on) Green else Color(0xFFB8BDBA), CircleShape)
                                .clickable {
                                    onChange(if (on) selected - n else if (selected.size < max) selected + n else selected)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(two(n), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, fontSize = (cell.value * 0.38f).sp)
                        }
                    }
                }
            }
            Text("${selected.size} of $max selected", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    logo: Boolean = false,
    floating: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (logo) Row(verticalAlignment = Alignment.CenterVertically) {
                        AppLogo(36.dp)
                        Spacer(Modifier.size(10.dp))
                        Column {
                            Text(title, fontWeight = FontWeight.Bold)
                            Text("Hillcrest Pickleball", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .85f))
                        }
                    } else Text(title)
                },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Court, titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                ),
            )
        },
        floatingActionButton = floating,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun InfoCard(onClick: (() -> Unit)? = null, container: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(14.dp),
        colors = if (container != null) CardDefaults.cardColors(containerColor = container) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
fun Chip(text: String, color: Color = MaterialTheme.colorScheme.primaryContainer) {
    Text(
        text,
        Modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
}

@Composable
fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

/** The app icon (pickleball court with a "49" ball), cropped like a launcher icon. */
@Composable
fun AppLogo(size: Dp) {
    Image(
        painterResource(R.drawable.ic_launcher_foreground), contentDescription = null,
        modifier = Modifier.size(size).clip(RoundedCornerShape(size / 4)).graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
    )
}

/** Court banner: four players in a game and two waiting their turn (Home and sign-in). */
@Composable
fun CourtBanner(modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.court_banner),
        contentDescription = "Pickleball court: four players in a game, two more waiting their turn",
        contentScale = ContentScale.Crop,
        modifier = modifier.fillMaxWidth().aspectRatio(640f / 220f).clip(RoundedCornerShape(14.dp)),
    )
}

/** Lotto 6/49 / Lotto Max choice, as a row of chips. */
@Composable
fun LotteryChoice(selected: com.lottogroup.app649.domain.Lottery, onSelect: (com.lottogroup.app649.domain.Lottery) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.lottogroup.app649.domain.Lotteries.all.forEach { l ->
            androidx.compose.material3.FilterChip(
                selected = l.id == selected.id,
                onClick = { onSelect(l) },
                label = { Text(l.name) },
            )
        }
    }
}
