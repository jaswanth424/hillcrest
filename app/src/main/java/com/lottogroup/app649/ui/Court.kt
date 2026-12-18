package com.lottogroup.app649.ui

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.Assignment
import com.lottogroup.app649.data.Publication

// The court look: screens are parts of a pickleball court seen from above. Lime = done, outlined = still waiting.

/** Lets a page header reach both screen edges although [Page] pads its content. */
fun Modifier.fullBleed(side: Dp = 16.dp) = layout { m, c ->
    val s = side.roundToPx()
    val w = c.maxWidth + 2 * s
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, p.height) { p.place(-s, 0) }
}

/** The green part of the court at the top of a page, with the blue edge below it. */
@Composable
fun CourtHeader(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fullBleed().background(Court).padding(bottom = 6.dp)) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxWidth().background(Green).padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun CourtTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)

/** A button on the court: lime for the main action, outlined in white for the others. */
@Composable
fun CourtButton(text: String, lime: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
    if (lime) Button(onClick, enabled = enabled, colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink)) { Text(text, maxLines = 1) }
    else OutlinedButton(onClick, enabled = enabled, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), line = Color.White) { Text(text, maxLines = 1) }

/** My numbers: lime balls as large as fit on one line. */
@Composable
fun BigBalls(numbers: List<Int>, max: Dp = 58.dp, result: DrawResult? = null) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val gap = 5.dp
    val n = numbers.size.coerceAtLeast(1)
    BallRow(numbers, ((maxWidth - gap * (n - 1)) / n).coerceAtMost(max), highlight = true, gap = gap, result = result)
}

@Composable
fun Dot(on: Boolean) = Box(Modifier.size(12.dp).background(if (on) Lime else Color.Transparent, CircleShape).border(2.dp, LocalContentColor.current, CircleShape))

/** "2 of 4 paid" as dots, for up to 10 people. */
@Composable
fun Dots(on: Int, of: Int) {
    if (of in 1..10) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(of) { Dot(it < on) } }
}

// ---------------------------------------------------------------- players

class PlayerLook(val skin: Long, val shirt: Long, val paddle: Long, val hair: Long, val reach: Float, val tilt: Float, val flip: Boolean = false)

private val LotteryPlayers = listOf(
    PlayerLook(0xFFF1C27D, 0xFFF97316, 0xFFFACC15, 0xFF3F2A14, -48f, -39f), PlayerLook(0xFF8D5524, 0xFFEC4899, 0xFF22D3EE, 0xFF111827, -38f, -29f))
private val SplitPlayers = listOf(
    PlayerLook(0xFFE0AC69, 0xFF0EA5E9, 0xFFF472B6, 0xFF1F2937, -52f, -43f, true), PlayerLook(0xFFC68642, 0xFFFACC15, 0xFFA78BFA, 0xFF4B2E16, -44f, -35f, true))

private fun DrawScope.limb(c: Long, x1: Float, y1: Float, x2: Float, y2: Float, w: Float) = drawLine(Color(c), Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round)
private fun DrawScope.box(c: Long, x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(Color(c), Offset(x, y), Size(w, h), CornerRadius(r))
private fun DrawScope.head(skin: Long, hair: Long) {
    drawCircle(Color(skin), 6f, Offset(0f, -48f))
    drawArc(Color(hair), 180f, 180f, true, Offset(-6f, -55f), Size(12f, 12f))
}

/** Same drawing as web/public/js/court.js; units are those of its viewBox, with the feet at 0,0. */
private fun DrawScope.player(p: PlayerLook) = withTransform({ if (p.flip) { scale(-1f, 1f, Offset.Zero); translate(-4f, 0f) } }) {
    drawOval(Color(0x35000000), Offset(-11f, -1.6f), Size(22f, 5.2f))
    limb(p.skin, -3f, -22f, -9f, -1f, 3.6f); limb(p.skin, 3f, -22f, 8f, -3f, 3.6f)
    limb(0xFFF8FAFC, -11f, -1f, -5f, -1f, 3f); limb(0xFFF8FAFC, 6f, -3f, 12f, -3f, 3f)
    box(0xFF1E293B, -6f, -27f, 12f, 9f, 2.5f); box(p.shirt, -6.5f, -42f, 13f, 17f, 5f)
    limb(p.skin, -5f, -38f, -11f, -28f, 3f); limb(p.skin, 5f, -38f, 13f, p.reach, 3f)
    translate(13f, p.reach) { rotate(p.tilt, Offset.Zero) { box(0xFF1F2937, -1.3f, -1f, 2.6f, 6f, 0f); box(p.paddle, -5f, -14f, 10f, 14f, 4.5f) } }
    head(p.skin, p.hair)
}

private fun DrawScope.sitter(x: Float, skin: Long, shirt: Long, paddle: Long, hair: Long) = translate(x, 62f) {
    limb(skin, -3f, -22f, -4f, -1f, 3.6f); limb(skin, 3f, -22f, 4f, -1f, 3.6f)
    limb(0xFFF8FAFC, -6f, -1f, -1f, -1f, 3f); limb(0xFFF8FAFC, 2f, -1f, 7f, -1f, 3f)
    box(0xFF1E293B, -6f, -27f, 12f, 9f, 2.5f); box(shirt, -6.5f, -42f, 13f, 17f, 5f)
    limb(skin, -5f, -38f, -8f, -24f, 3f); limb(skin, 5f, -38f, 8f, -24f, 3f)
    translate(9f, -22f) { rotate(10f, Offset.Zero) { box(0xFF1F2937, -1.3f, 0f, 2.6f, 6f, 0f); box(paddle, -5f, 5f, 10f, 13f, 4.5f) } }
    head(skin, hair)
}

@Composable
private fun Kitchen(players: List<PlayerLook>, height: Dp) = Row(
    Modifier.fillMaxWidth().height(height).background(KitchenGreen), Arrangement.SpaceEvenly, Alignment.Bottom,
) {
    players.forEachIndexed { i, p ->
        Canvas(Modifier.offset(y = if (i == 1) (-10).dp else 0.dp).requiredSize(54.dp, 92.dp)) {
            val k = size.height / 69f
            scale(k, k, Offset.Zero) { translate(18f, 66f) { player(p) } }
        }
    }
}

/** The two people waiting next to "Next up". */
@Composable
fun Bench() = Canvas(Modifier.size(150.dp, 87.dp)) {
    val k = size.width / 110f
    scale(k, k, Offset.Zero) {
        box(0xFF6B2F0A, 12f, 40f, 4f, 24f, 0f); box(0xFF6B2F0A, 94f, 40f, 4f, 24f, 0f); box(0xFF9A3F10, 6f, 36f, 98f, 7f, 2f)
        sitter(36f, 0xFFFFDBAC, 0xFFA3E635, 0xFFF97316, 0xFF7C4A1E)
        sitter(74f, 0xFFA0662F, 0xFFF43F5E, 0xFF38BDF8, 0xFF111827)
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White))

/** Home: the whole court is the menu, one app on each side of the net. */
@Composable
fun CourtMenu(onLottery: () -> Unit, onSplit: () -> Unit, lottery: @Composable ColumnScope.() -> Unit, split: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.fillMaxWidth().background(Green).border(3.dp, Color.White).padding(3.dp)) {
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onLottery)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = lottery)
                Line(); Kitchen(LotteryPlayers, 92.dp)
            }
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val over = 10.dp.toPx(); val t = 3.dp.toPx()
                drawRect(Color.White, Offset(-over, 0f), Size(size.width + 2 * over, size.height))
                drawRect(Color(0xFF64748B), Offset(-over, t), Size(size.width + 2 * over, size.height - 2 * t))
                drawCircle(Ink, 7.dp.toPx(), Offset(-over, center.y)); drawCircle(Ink, 7.dp.toPx(), Offset(size.width + over, center.y))
            }
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSplit)) {
                Kitchen(SplitPlayers, 116.dp); Line()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = split)
            }
        }
    }
}

// ---------------------------------------------------------------- a round of numbers

/** My numbers large, everyone else's small below, and the admin's publish button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoundCourt(vm: AppViewModel, me: AppUser, p: Publication) {
    var editing by remember(p.id) { mutableStateOf(false) }
    var confirmLock by remember(p.id) { mutableStateOf(false) }
    var confirmFinal by remember(p.id) { mutableStateOf(false) }
    var shown by remember(p.id) { mutableStateOf<String?>(null) }
    val mine = p.assignments.firstOrNull { it.uid == me.uid }
    val others = p.assignments.filter { it.uid != me.uid }
        .sortedWith(compareBy<Assignment> { if (p.isOpen && !it.lockedIn) 1 else 0 }.thenBy { it.name.lowercase() })
    val total = p.assignments.size
    val winning by vm.winning.collectAsStateWithLifecycle()
    val result = drawResult(p, winning)
    val where = "${p.groupName}, ${p.lotteryDef.name}."

    Column(Modifier.fullBleed().background(Court).padding(bottom = 6.dp)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxWidth().background(Green).padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CourtTitle(when {
                    mine == null -> p.groupName
                    !p.isOpen -> "Your final numbers"
                    mine.lockedIn -> "You're locked in"
                    else -> "Your numbers"
                })
                Text(when {
                    !p.isOpen -> "$where Published ${day(p.finalizedAt ?: p.createdAt)}. Nobody can change these now."
                    mine == null -> "$where Sent ${day(p.createdAt)} by ${p.adminName}."
                    mine.lockedIn -> if (me.isAdmin) "$where Release your lock if you need to change them." else "$where Ask an admin if you need to change them."
                    else -> "$where Change them as often as you like until you lock in."
                })
                if (mine != null) BigBalls(mine.numbers, result = result)
                if (result != null) {
                    if (result.draw == null) Text("For the draw on ${drawDay(result.date)}. When the winning numbers are added, the ones that match are coloured here.")
                    else {
                        if (mine != null) Text("${result.text(mine.numbers)}.", fontWeight = FontWeight.Bold)
                        Text("Winning numbers for ${drawDay(result.date)}:")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            BallRow(result.winning, 30.dp, plain = true, gap = 4.dp)
                            Text("Bonus ${two(result.draw.bonus)}", maxLines = 1)
                        }
                    }
                }
                if (mine != null) {
                    if (mine.modified) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Changed ${if (mine.modCount > 1) "${mine.modCount} times" else "once"}. First numbers:")
                        BallRow(mine.originalNumbers, 28.dp, muted = true, gap = 4.dp)
                    }
                    if (p.isOpen) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!mine.lockedIn) {
                            CourtButton("Lock in numbers", lime = true, enabled = !vm.busy) { confirmLock = true }
                            CourtButton("Change numbers", enabled = !vm.busy) { editing = true }
                        } else if (me.isAdmin) CourtButton("Release my lock", enabled = !vm.busy) { shown = me.uid }
                    }
                }
            }
        }
        Line()
        CompositionLocalProvider(LocalContentColor provides Ink) {
            Column(Modifier.fillMaxWidth().background(KitchenGreen).padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (mine != null) "Everyone else" else "Everyone's numbers", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(if (p.isOpen) "${p.lockedCount} of $total locked in" else "$total ${if (total == 1) "member" else "members"}", fontWeight = FontWeight.Bold)
                }
                if (others.isEmpty()) Text("Nobody else is in this round.")
                others.forEach { a -> CrewRow(p, a, result) { shown = a.uid } }
                if (p.isOpen && others.isNotEmpty()) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Dot(true); Text("Locked in", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyMedium)
                    Dot(false); Text("Still choosing", style = MaterialTheme.typography.bodyMedium)
                }
                if (me.isAdmin && p.isOpen) Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Line()
                    Text(if (p.allLockedIn) "Everyone has locked in. After you publish, nobody can change these numbers."
                        else "Tap a name to lock in for that person or release their lock. You can publish when everyone has locked in.")
                    Button(onClick = { confirmFinal = true }, enabled = p.allLockedIn && !vm.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White, disabledContainerColor = Ink.copy(alpha = .45f), disabledContentColor = Color.White.copy(alpha = .75f)),
                    ) { Text("Publish final numbers") }
                }
            }
        }
    }

    if (editing && mine != null) ChangeNumbersDialog(
        lottery = p.lotteryDef,
        initial = mine.numbers.toSet(),
        onDismiss = { editing = false },
        onSubmit = { nums, force, onWarn -> vm.changeMyNumbers(p, nums, force, onWarn) { editing = false } },
    )
    if (confirmLock && mine != null) AlertDialog(
        onDismissRequest = { confirmLock = false },
        title = { Text("Lock in your numbers?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BigBalls(mine.numbers, 40.dp)
                Text("After this you can't change them unless an administrator releases your lock.")
            }
        },
        confirmButton = { TextButton(onClick = { vm.lockIn(p, mine); confirmLock = false }) { Text("Lock in") } },
        dismissButton = { TextButton(onClick = { confirmLock = false }) { Text("Cancel") } },
    )
    p.assignments.firstOrNull { it.uid == shown }?.let { a -> MemberDialog(vm, me, p, a, result?.still()) { shown = null } }
    if (confirmFinal) AlertDialog(
        onDismissRequest = { confirmFinal = false },
        title = { Text("Publish final numbers?") },
        text = { Text("Nobody will be able to change these numbers again, and they are saved permanently.") },
        confirmButton = { TextButton(onClick = { confirmFinal = false; vm.finalizePublication(p) }) { Text("Publish") } },
        dismissButton = { TextButton(onClick = { confirmFinal = false }) { Text("Cancel") } },
    )
}

/** One person's line: small enough to glance over the whole group. */
@Composable
private fun CrewRow(p: Publication, a: Assignment, result: DrawResult?, onClick: () -> Unit) {
    val done = !p.isOpen || a.lockedIn
    val state = if (!p.isOpen) "Final" else if (a.lockedIn) "Locked in" else "Still choosing"
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).clearAndSetSemantics {
            contentDescription = "${a.name}: ${a.numbers.sorted().joinToString()}. $state${if (result?.draw != null) ". ${result.text(a.numbers)}" else ""}"
            role = Role.Button
            onClick { onClick(); true }
        }.heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(a.name, Modifier.weight(1f).padding(end = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BallRow(a.numbers, if (a.numbers.size > 6) 27.dp else 31.dp, highlight = done, plain = true, gap = 3.dp, result = result)
    }
}

/** One member's numbers; an admin can also lock in for them or release their lock. */
@Composable
private fun MemberDialog(vm: AppViewModel, me: AppUser, p: Publication, a: Assignment, result: DrawResult?, onDismiss: () -> Unit) {
    val self = a.uid == me.uid
    val act = me.isAdmin && p.isOpen
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(a.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!p.isOpen || a.lockedIn) BigBalls(a.numbers, 40.dp, result) else BallRow(a.numbers, if (a.numbers.size > 6) 33.dp else 38.dp, gap = 4.dp)
                if (result?.draw != null) Text("${result.text(a.numbers)}.")
                Text(when {
                    !p.isOpen -> "These numbers are final."
                    a.lockedIn -> "Locked in ${day(a.lockedAt)}."
                    else -> "Still choosing. These can change until they lock in."
                })
                if (a.modified) { Muted("First numbers:"); BallRow(a.originalNumbers, 28.dp, muted = true, gap = 4.dp) }
                if (act) Text(
                    if (a.lockedIn) "${if (self) "You" else a.name} will be able to change the numbers again, and must lock in again before you can publish."
                    else "${a.name} won't be able to change these unless you release the lock."
                )
            }
        },
        confirmButton = {
            if (!act) TextButton(onClick = onDismiss) { Text("Close") }
            else TextButton(enabled = !vm.busy, onClick = { if (a.lockedIn) vm.releaseLock(p, a) else vm.lockIn(p, a); onDismiss() }) { Text(if (a.lockedIn) "Release lock" else "Lock in for them") }
        },
        dismissButton = { if (act) TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
