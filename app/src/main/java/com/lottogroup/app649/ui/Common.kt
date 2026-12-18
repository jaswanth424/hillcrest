package com.lottogroup.app649.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Typography
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextOverflow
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
import com.lottogroup.app649.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.google.firebase.Timestamp
import com.lottogroup.app649.data.Publication
import com.lottogroup.app649.data.WinningRecord
import com.lottogroup.app649.domain.DrawMatch
import com.lottogroup.app649.domain.Lotteries
import com.lottogroup.app649.domain.Lottery
import java.text.SimpleDateFormat
import java.util.Locale

/** Top bar / court blue, matching the app icon and the court banner. */
val Court = Color(0xFF1D4ED8)
val Green = Color(0xFF15803D)
val KitchenGreen = Color(0xFF16A34A)
/** The one signal: lime = done or chosen, outlined = still waiting. */
val Lime = Color(0xFFD4F04A)
/** A number that was drawn. */
val Win = Color(0xFFFF8A1F)
val Ink = Color(0xFF0B1F5C)
val Soft = Color(0xFF4A5785)
val Rule = Color(0xFFD5DCEF)
val Tint = Color(0xFFEEF3FF)

private val colors: ColorScheme = lightColorScheme(
    primary = Court, onPrimary = Color.White, primaryContainer = Lime, onPrimaryContainer = Ink,
    secondary = Green, onSecondary = Color.White, secondaryContainer = Lime, onSecondaryContainer = Ink,
    background = Color.White, onBackground = Ink, surface = Color.White, onSurface = Ink, onSurfaceVariant = Soft,
    surfaceVariant = Tint, surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Tint, surfaceTint = Color.White,
    outline = Color(0xFF7C88B0), outlineVariant = Rule, error = Color(0xFFB3261E), inverseSurface = Ink, inverseOnSurface = Color.White,
)

@OptIn(ExperimentalTextApi::class)
private fun family(font: Int, vararg weights: Int) = FontFamily(weights.map {
    Font(font, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
val BodyFont = family(R.font.sofia_sans, 400, 500, 700)
/** Headings, amounts and the numbers on the balls. */
val HeadFont = family(R.font.sofia_sans_extra_condensed, 800)

private fun head(size: Int) = TextStyle(fontFamily = HeadFont, fontWeight = FontWeight.ExtraBold, fontSize = size.sp, lineHeight = (size * 1.05f).sp)
private fun body(size: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = BodyFont, fontWeight = weight, fontSize = size.sp, lineHeight = (size * 1.42f).sp)
private val type = Typography(
    displayLarge = head(52), displayMedium = head(46), displaySmall = head(42),
    headlineLarge = head(40), headlineMedium = head(38), headlineSmall = head(30),
    titleLarge = head(28), titleMedium = body(18, FontWeight.Bold), titleSmall = body(16, FontWeight.Bold),
    bodyLarge = body(17), bodyMedium = body(16), bodySmall = body(14),
    labelLarge = body(16, FontWeight.Bold), labelMedium = body(14), labelSmall = body(13),
)

@Composable
fun LottoTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = type, content = content)

// The app's buttons: same names and parameters as Material's, with the court look.
@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.buttonColors(), content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.Button(onClick, modifier.heightIn(min = 48.dp), enabled, RoundedCornerShape(8.dp), colors, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), content = content)

@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = Ink), line: Color = Rule, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled, RoundedCornerShape(8.dp), colors, border = BorderStroke(2.dp, if (enabled) line else line.copy(alpha = .5f)), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), content = content)

fun fmt(ts: Timestamp?): String =
    ts?.toDate()?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(it) } ?: "—"

/** "Thursday, December 17", or "just now" until the server has set the time. */
fun day(ts: Timestamp?): String = ts?.toDate()?.let { SimpleDateFormat("EEEE, MMMM d", Locale.CANADA).format(it) } ?: "just now"

/** A draw date (yyyy-MM-dd) in words. */
fun drawDay(s: String): String = runCatching {
    java.time.LocalDate.parse(s).format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.CANADA))
}.getOrDefault(s)

fun two(n: Int) = n.toString().padStart(2, '0')

/** Lime with holes = picked or done, outlined = waiting, [muted] = earlier numbers, [won] = drawn (orange with a ring). [plain] leaves the holes out on small balls. */
@Composable
fun Ball(n: Int, size: Dp = 36.dp, highlight: Boolean = false, muted: Boolean = false, plain: Boolean = false, won: Boolean = false) {
    val line = if (LocalContentColor.current == Color.White) Color.White else if (muted) Soft else Ink
    val look = if (won) Modifier.background(Win, CircleShape).border(if (plain) 2.dp else 3.dp, line, CircleShape) else if (highlight) Modifier.background(Lime, CircleShape).drawBehind {
        if (!plain) for (i in 0 until 10) {
            val a = i * Math.PI / 5
            val r = this.size.minDimension / 2 * .82f
            drawCircle(Color(0xFF8DA81F), this.size.minDimension * .04f, Offset(center.x + r * kotlin.math.cos(a).toFloat(), center.y + r * kotlin.math.sin(a).toFloat()))
        }
    } else Modifier.border(if (muted || plain) 1.5.dp else 2.dp, line, CircleShape)
    Box(Modifier.size(size).then(look), contentAlignment = Alignment.Center) {
        // Sized to the ball, which has a fixed size: the system font scale would push the digits out of it.
        val px = with(LocalDensity.current) { (size * (if (plain || muted) .6f else .54f)).toSp() }
        Text(two(n), style = TextStyle(fontFamily = HeadFont, fontWeight = FontWeight.ExtraBold, fontSize = px, lineHeight = px), color = if (highlight || won) Ink else line, maxLines = 1, softWrap = false)
    }
}

@Composable
fun BallRow(numbers: List<Int>, size: Dp = 36.dp, highlight: Boolean = false, muted: Boolean = false, plain: Boolean = false, gap: Dp = 6.dp, result: DrawResult? = null) {
    val said = numbers.sorted().joinToString(", ")
    Row(Modifier.clearAndSetSemantics { contentDescription = said }, horizontalArrangement = Arrangement.spacedBy(gap)) {
        numbers.sorted().forEach { n ->
            val won = result != null && n in result.winning
            if (won) Box(Modifier.graphicsLayer { translationY = -(result?.jump?.value ?: 0f) * size.toPx() }) { Ball(n, size, highlight, muted, plain, won = true) }
            else Ball(n, size, highlight, muted, plain)
        }
    }
}

/** The draw a final round belongs to. [draw] is null until the admin has added it; [jump] moves the matched balls. */
class DrawResult(val date: String, val draw: WinningRecord?, val jump: State<Float>?) {
    val winning get() = draw?.numbers.orEmpty()
    fun text(numbers: List<Int>): String {
        val m = DrawMatch.matched(numbers, winning)
        return if (m.isEmpty()) "None of these numbers were drawn" else "${m.size} ${if (m.size == 1) "number" else "numbers"} matched: ${m.joinToString()}"
    }
    /** The same result without the jumping, for pop-ups. */
    fun still() = DrawResult(date, draw, null)
}

/** Null while the round is open. When the draw is there, its matched numbers jump once a second, 5 times, each time the page opens. */
@Composable
fun drawResult(p: Publication, winning: List<WinningRecord>): DrawResult? {
    if (p.isOpen) return null
    val published = (p.finalizedAt ?: p.createdAt)?.toDate()?.time ?: System.currentTimeMillis()
    val date = remember(p.lottery, published) { DrawMatch.nextDrawDate(p.lotteryDef, DrawMatch.torontoDay(published)) }
    val draw = winning.firstOrNull { it.lottery == p.lottery && it.drawDate == date }
    val jump = remember(p.id) { Animatable(0f) }
    var jumped by rememberSaveable(p.id, draw?.id) { mutableStateOf(false) } // not again when scrolled back into view
    LaunchedEffect(p.id, draw?.id) {
        if (draw == null || jumped) return@LaunchedEffect
        jumped = true
        repeat(5) {
            jump.animateTo(0f, keyframes {
                durationMillis = 1000
                0f at 0 using FastOutSlowInEasing
                .42f at 280 using FastOutSlowInEasing
                0f at 600 using FastOutSlowInEasing
                .1f at 780 using FastOutSlowInEasing
            })
        }
    }
    return DrawResult(date, draw, jump.asState())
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
                        val digits = with(LocalDensity.current) { (cell * 0.5f).toSp() } // fits the fixed cell at any font scale
                        Box(
                            Modifier
                                .size(cell)
                                .background(if (on) Lime else Color.White, CircleShape)
                                .border(if (on) 2.dp else 1.dp, if (on) Ink else Rule, CircleShape)
                                // TalkBack: "Number 7, checked" / "not checked", like a checkbox.
                                .toggleable(on, role = Role.Checkbox) {
                                    onChange(if (on) selected - n else if (selected.size < max) selected + n else selected)
                                }
                                .clearAndSetSemantics { contentDescription = "Number $n" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(two(n), fontFamily = HeadFont, fontWeight = FontWeight.ExtraBold, fontSize = digits, lineHeight = digits)
                        }
                    }
                }
            }
            Text("${selected.size} of $max selected", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Title on a green band across the page, with optional lines and buttons below it. */
@Composable
fun PageBand(title: String, vararg lines: String, actions: (@Composable RowScope.() -> Unit)? = null) = CourtHeader {
    CourtTitle(title)
    lines.filter { it.isNotBlank() }.forEach { Text(it) }
    if (actions != null) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
}

/** One page: the blue top bar, then [band] (the title by default), then [content]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    brand: String = "Lotto Group 6/49",
    container: Color = Color.White,
    band: (@Composable () -> Unit)? = { PageBand(title) },
    floating: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Scaffold(
        containerColor = container,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppLogo(36.dp)
                        Spacer(Modifier.size(10.dp))
                        Column {
                            Text(brand, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Hillcrest Pickleball", style = MaterialTheme.typography.labelMedium.copy(lineHeight = 16.sp), color = Color.White)
                        }
                    }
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
            // TalkBack announces the page's name when a new page opens.
            Modifier.fillMaxSize().padding(pad).imePadding().semantics { paneTitle = title },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (band == null) 12.dp else 0.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (band != null) item(key = "band") { band() }
            content()
        }
    }
}

@Composable
fun InfoCard(onClick: (() -> Unit)? = null, container: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Card(
        modifier = Modifier.fillMaxWidth().clip(shape).let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = shape,
        border = if (container == null) BorderStroke(1.dp, Rule) else null,
        colors = CardDefaults.cardColors(containerColor = container ?: Color.White, contentColor = Ink),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** A small state label. White ones are outlined: still waiting. */
@Composable
fun Chip(text: String, color: Color = Tint) {
    val shape = RoundedCornerShape(4.dp)
    Text(
        text,
        Modifier.background(color, shape).border(1.5.dp, if (color == Color.White) Ink else Color.Transparent, shape).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium, color = Ink,
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp).semantics { heading() })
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

/** Court banner: four players in a game and two waiting their turn (sign-in). */
@Composable
fun CourtBanner(modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.court_banner),
        contentDescription = "Pickleball court: four players in a game, two more waiting their turn",
        contentScale = ContentScale.Crop,
        modifier = modifier.fillMaxWidth().aspectRatio(640f / 220f),
    )
}

/** Lotto 6/49 and Lotto Max as two tabs. */
@Composable
fun LotteryTabs(selected: Lottery, onSelect: (Lottery) -> Unit) {
    val at = Lotteries.all.indexOfFirst { it.id == selected.id }
    TabRow(at, Modifier.fullBleed(), containerColor = Color.White, contentColor = Ink, divider = { HorizontalDivider(color = Rule, thickness = 2.dp) }, indicator = { pos ->
        TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(pos[at]), height = 6.dp, color = Court)
    }) {
        Lotteries.all.forEach { l ->
            Tab(l.id == selected.id, { onSelect(l) }, Modifier.heightIn(min = 52.dp), selectedContentColor = Ink, unselectedContentColor = Soft) {
                Text(l.name, style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp))
            }
        }
    }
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
