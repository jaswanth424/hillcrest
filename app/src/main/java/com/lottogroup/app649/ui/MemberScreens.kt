package com.lottogroup.app649.ui

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.Publication
import com.lottogroup.app649.data.Status
import com.lottogroup.app649.data.WinningRecord
import com.lottogroup.app649.domain.Lotteries
import com.lottogroup.app649.domain.Lottery

private fun Publication.mine(uid: String) = assignments.firstOrNull { it.uid == uid }

private fun myRounds(pubs: List<Publication>, uid: String) = pubs.filter { uid in it.memberIds && it.mine(uid) != null }

/** The round to show first: one I still have to lock in, then any open one, then my newest. */
private fun firstRound(mine: List<Publication>, uid: String) =
    mine.firstOrNull { it.isOpen && it.mine(uid)?.lockedIn == false } ?: mine.firstOrNull { it.isOpen } ?: mine.firstOrNull()

private class Todo(val title: String, val sub: String, val label: String, val to: Screen)

/** Home: the court is the menu. Lottery on one side of the net, SplitBill on the other, then what needs doing. */
@Composable
fun HomeScreen(vm: AppViewModel, me: AppUser) {
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val mine = myRounds(pubs, me.uid)
    val first = firstRound(mine, me.uid)
    val my = first?.mine(me.uid)
    val winning by vm.winning.collectAsStateWithLifecycle()
    val pending = if (me.isAdmin) users.filter { it.status == Status.PENDING } else emptyList()
    val (owe, owed) = splitTotals(vm.split)

    val todo = buildList {
        mine.filter { it.isOpen && it.mine(me.uid)?.lockedIn == false }
            .forEach { add(Todo("Lock in your numbers", "${it.groupName}, ${it.lotteryDef.name}", "Review numbers", Screen.PublicationDetail(it.id))) }
        vm.split.toConfirm.forEach { (o, m) -> add(Todo("${m.s.name} says they paid you ${money(m.cents, o.bill.currency)}", "${o.bill.shop}, ${whenText(o.bill)}", "Check payment", Screen.SplitHome)) }
        if (me.isAdmin) pubs.filter { it.isOpen && it.allLockedIn }
            .forEach { add(Todo("Everyone has locked in", "${it.groupName}, ${it.lotteryDef.name}", "Publish numbers", Screen.PublicationDetail(it.id))) }
        if (pending.size == 1) add(Todo("${pending[0].name} wants to join", "Registered ${day(pending[0].createdAt)}", "Review request", Screen.UserDetail(pending[0].uid)))
        else if (pending.size > 1) add(Todo("${pending.size} people want to join", "They are waiting for your approval", "Review requests", Screen.Users))
    }

    Page("Home", onBack = null, container = Court, band = null, actions = {
        TextButton(onClick = vm::signOut) { Text("Sign out", color = Color.White) }
    }) {
        item {
            CourtMenu({ vm.go(Screen.Lottery) }, { vm.go(Screen.SplitHome) }, lottery = {
                Text("Lottery", style = MaterialTheme.typography.displayLarge)
                Text(when {
                    first == null || my == null -> "Lotto 6/49 and Lotto Max numbers for your group."
                    !first.isOpen -> "Your final ${first.lotteryDef.name} numbers."
                    my.lockedIn -> "You're locked in for ${first.lotteryDef.name}."
                    else -> "Your ${first.lotteryDef.name} numbers are ready to review."
                })
                if (my != null) Column(Modifier.padding(top = 6.dp)) { BigBalls(my.numbers, 52.dp, drawResult(first, winning)) }
            }, split = {
                Text("SplitBill", style = MaterialTheme.typography.displayLarge)
                Text("Split a coffee bill and settle up with friends.")
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column { Text("You owe"); Text(owe, style = MaterialTheme.typography.headlineLarge) }
                    Column { Text("You're owed"); Text(owed, style = MaterialTheme.typography.headlineLarge) }
                }
            })
        }
        item {
            Column(Modifier.padding(top = 10.dp)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        Text("Next up", Modifier.weight(1f).padding(bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                        Bench()
                    }
                }
                Surface(shape = RoundedCornerShape(4.dp), color = Color.White, contentColor = Ink) {
                    Column(Modifier.fillMaxWidth()) {
                        if (todo.isEmpty()) Column(Modifier.padding(16.dp)) {
                            Text("You're all caught up", fontWeight = FontWeight.Bold)
                            Muted("New numbers and payments to check will show here.")
                        }
                        todo.forEachIndexed { i, t ->
                            if (i > 0) HorizontalDivider(color = Rule)
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(t.title, fontWeight = FontWeight.Bold); Muted(t.sub) }
                                Button(onClick = { vm.go(t.to) }) { Text(t.label) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** My current round, then the last draws and everything to look up. Admin tools are at the end. */
@Composable
fun LotteryScreen(vm: AppViewModel, me: AppUser, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val winning by vm.winning.collectAsStateWithLifecycle()
    val myGroups = groups.filter { me.uid in it.memberIds }
    val mine = myRounds(pubs, me.uid)
    val first = firstRound(mine, me.uid)
    val others = mine.filter { it !== first }.take(3)
    val pending = users.count { it.status == Status.PENDING }

    Page("Lottery", onBack, band = {
        if (first != null) RoundCourt(vm, me, first)
        else PageBand("Lottery", "No numbers have been sent to you yet. They show here as soon as your admin sends them.")
    }) {
        if (others.isNotEmpty()) item { SectionTitle("Your other rounds") }
        items(others, key = { "p" + it.id }) { p -> PublicationCard(p, me.uid, winning) { vm.go(Screen.PublicationDetail(p.id)) } }

        Lotteries.all.forEach { lot ->
            val w = winning.firstOrNull { it.lottery == lot.id }
            if (w != null) item(key = "w" + lot.id) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Last ${lot.name} draw")
                    Muted("${drawDay(w.drawDate)}. Bonus number ${two(w.bonus)}.")
                    BallRow(w.numbers)
                }
            }
        }

        item { SectionTitle("Look up") }
        item { Tile("Past winning numbers", "Lotto 6/49 and Lotto Max") { vm.go(Screen.Winning) } }
        items(myGroups, key = { "g" + it.id }) { g -> Tile(g.name, "Your group, ${g.memberIds.size} members") { vm.go(Screen.GroupDetail(g.id)) } }
        item { Tile("Published numbers", if (me.isAdmin) "Every round, for all groups" else "Every round you've been part of") { vm.go(Screen.Publications) } }
        if (myGroups.isEmpty()) item { Muted("You aren't in a group yet. An admin can add you to one.") }

        if (me.isAdmin) {
            item { SectionTitle("Run the group") }
            item { Tile("Users and approvals", "Approve people, set roles and permissions", if (pending > 0) "$pending waiting" else null) { vm.go(Screen.Users) } }
            item { Tile("Groups", "Create groups and choose members") { vm.go(Screen.Groups) } }
            item { Tile("Generate numbers", "Start a new round for a group") { vm.go(Screen.Generate) } }
            item { Tile("Add a winning draw", "From a photo, a file or by hand") { vm.go(Screen.Winning) } }
            item { Tile("Audit trail", "Who changed what, and when") { vm.go(Screen.Audit) } }
        }
    }
}

@Composable
private fun Tile(title: String, subtitle: String, badge: String? = null, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Muted(subtitle)
        }
        if (badge != null) Chip(badge, Lime)
    }
}

@Composable
fun PublicationCard(p: Publication, myUid: String, winning: List<WinningRecord>, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    val mine = p.mine(myUid)
    Text("${p.groupName}, ${p.lotteryDef.name}", style = MaterialTheme.typography.titleMedium)
    Muted(day(p.createdAt))
    if (p.isOpen) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Dots(p.lockedCount, p.assignments.size)
        Text("${p.lockedCount} of ${p.assignments.size} locked in")
    } else Chip("Final", Lime)
    val result = drawResult(p, winning)
    if (mine != null) {
        if (result?.draw != null) VSpace(4.dp) // room for the jump
        BallRow(mine.numbers, highlight = !p.isOpen || mine.lockedIn, result = result)
        if (p.isOpen && !mine.lockedIn) Text("Review your numbers and lock them in")
    } else {
        Muted("${p.assignments.size} members, sent by ${p.adminName}")
    }
    if (result != null) Muted(if (result.draw == null) "For the draw on ${drawDay(result.date)}. Winning numbers not added yet"
        else "Draw on ${drawDay(result.date)}${if (mine != null) ". ${result.text(mine.numbers)}" else ""}")
}

@Composable
fun PublicationsScreen(vm: AppViewModel, me: AppUser, onBack: () -> Unit) {
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val winning by vm.winning.collectAsStateWithLifecycle()
    val lot = vm.pubLottery ?: pubs.firstOrNull()?.lotteryDef ?: Lotteries.L649
    val list = pubs.filter { it.lottery == lot.id }
    Page("Published numbers", onBack) {
        item { LotteryTabs(lot) { vm.pubLottery = it } }
        if (list.isEmpty()) item { Muted("No ${lot.name} numbers have been published yet.") }
        items(list, key = { it.id }) { p -> PublicationCard(p, me.uid, winning) { vm.go(Screen.PublicationDetail(p.id)) } }
    }
}

@Composable
fun GroupDetailScreen(vm: AppViewModel, me: AppUser, groupId: String, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val g = groups.firstOrNull { it.id == groupId }
    val winning by vm.winning.collectAsStateWithLifecycle()
    Page("Group", onBack, band = {
        if (g == null) PageBand("Group")
        else PageBand(g.name, "${g.memberIds.size} ${if (g.memberIds.size == 1) "member" else "members"}", actions = if (!me.isAdmin) null else ({
            CourtButton("Generate numbers", lime = true) { vm.draftGroupId = g.id; vm.discardDraft(); vm.go(Screen.Generate) }
            CourtButton("Edit group") { vm.go(Screen.GroupEdit(g.id)) }
        }))
    }) {
        if (g == null) { item { Muted("This group is not available.") }; return@Page }
        item { SectionTitle("Members") }
        item {
            if (vm.canSeeMembers(me)) Text(g.memberIds.map { g.memberNames[it] ?: "Unknown" }.sortedBy { it.lowercase() }.joinToString(", "))
            else Muted("Your administrator has not enabled viewing the member list.")
        }
        item { SectionTitle("Numbers for this group") }
        val list = pubs.filter { it.groupId == g.id }
        if (list.isEmpty()) item { Muted("No numbers have been sent to this group yet.") }
        items(list, key = { it.id }) { p -> PublicationCard(p, me.uid, winning) { vm.go(Screen.PublicationDetail(p.id)) } }
    }
}

@Composable
fun PublicationDetailScreen(vm: AppViewModel, me: AppUser, pubId: String, onBack: () -> Unit) {
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val p = pubs.firstOrNull { it.id == pubId }
    var confirmDelete by remember { mutableStateOf(false) }
    Page("Numbers", onBack, band = { if (p != null) RoundCourt(vm, me, p) else PageBand("Numbers") }) {
        if (p == null) item { Muted("Loading… If this stays empty, this round isn't available to you.") }
        else item {
            val final = if (!p.isOpen && p.finalizedAt != null) " Final numbers published ${fmt(p.finalizedAt)} by ${p.finalizedByName}." else ""
            Text("Sent ${fmt(p.createdAt)} by ${p.adminName}.$final Round ${p.id}.", style = MaterialTheme.typography.bodySmall, color = Soft)
        }
        if (p != null && me.isAdmin) item {
            OutlinedButton(
                enabled = !vm.busy,
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Delete this round") }
        }
    }
    if (confirmDelete && p != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this round?") },
        text = {
            Text(
                "${p.groupName}, ${p.lotteryDef.name}, ${if (p.isOpen) "sent" else "published"} ${fmt(p.finalizedAt ?: p.createdAt)}.\n\n" +
                    "It disappears for everyone and can't be brought back." +
                    if (p.isOpen) "" else " Its combinations can be generated again, so don't delete a round you bought tickets for."
            )
        },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteRound(p) }) { Text("Delete round", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

/** Full-width dialog so the whole grid (1–49, or 1–52 for Lotto Max) is always visible. */
@Composable
internal fun ChangeNumbersDialog(
    lottery: Lottery,
    initial: Set<Int>,
    onDismiss: () -> Unit,
    onSubmit: (nums: List<Int>, force: Boolean, onWarn: (String) -> Unit) -> String?,
) {
    var picked by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Choose your ${lottery.pick} ${lottery.name} numbers", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Muted("Pick any ${lottery.pick} numbers from 1 to ${lottery.max}. You can change them again until you lock in.")
                NumberPickerGrid(picked, { picked = it; error = null; warning = null }, max = lottery.pick, top = lottery.max)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val w = warning
                if (w != null) {
                    InfoCard(container = Lime) {
                        Text(w, fontWeight = FontWeight.SemiBold)
                        Text("Do you still want to use these numbers?")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { warning = null }) { Text("Choose different numbers") }
                        TextButton(onClick = {
                            warning = null
                            error = onSubmit(picked.sorted(), true) { warning = it }
                        }) { Text("Use anyway") }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        TextButton(onClick = {
                            error = if (picked.size != lottery.pick) "Pick exactly ${lottery.pick} numbers."
                            else if (picked == initial) "Pick a different combination."
                            else onSubmit(picked.sorted(), false) { warning = it }
                        }) { Text("Save numbers") }
                    }
                }
            }
        }
    }
}
