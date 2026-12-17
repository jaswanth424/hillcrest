package com.lottogroup.app649.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.lottogroup.app649.R
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lottogroup.app649.data.Assignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.Publication
import com.lottogroup.app649.data.Roles
import com.lottogroup.app649.data.Status
import com.lottogroup.app649.domain.Lottery

/** Home: one button per app. Users and approvals are shared by both. */
@Composable
fun HomeScreen(vm: AppViewModel, me: AppUser) {
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val toLock = pubs.count { p -> p.isOpen && p.assignments.any { it.uid == me.uid && !it.lockedIn } }
    val toConfirm = vm.split.toConfirm.size
    val pending = users.count { it.status == Status.PENDING }

    Page("Lotto Group 6/49", onBack = null, logo = true, actions = {
        TextButton(onClick = vm::signOut) { Text("Sign out", color = Color.White) }
    }) {
        item { CourtBanner() }
        item {
            InfoCard(container = MaterialTheme.colorScheme.primaryContainer) {
                Text("Hi, ${me.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip(Roles.label(me.role), Gold) }
            }
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton("Lottery", "Lotto 6/49 and Lotto Max numbers", if (toLock > 0) "$toLock to lock in" else null,
                    listOf(Color(0xFF2563EB), Color(0xFF1E3A8A)), onClick = { vm.go(Screen.Lottery) }) {
                    Box(Modifier.size(72.dp)) {
                        Ball(49, 40.dp, highlight = true)
                        Box(Modifier.align(Alignment.BottomEnd)) { Ball(7, 38.dp) }
                    }
                }
                AppButton("SplitBill", "Split a coffee bill with friends", if (toConfirm > 0) "$toConfirm to confirm" else null,
                    listOf(Color(0xFF0F8A63), Color(0xFF064E38)), onClick = { vm.go(Screen.SplitHome) }) {
                    Image(painterResource(R.drawable.ic_splitbill), contentDescription = null, Modifier.size(72.dp))
                }
            }
        }
        if (me.isAdmin && pending > 0) item {
            InfoCard(onClick = { vm.go(Screen.Users) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Users & approvals", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Badge { Text("$pending pending") }
                }
                Muted("New people are waiting for your approval")
            }
        }
    }
}

@Composable
private fun RowScope.AppButton(title: String, subtitle: String, badge: String?, colors: List<Color>, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(colors))
            .clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 20.dp), contentAlignment = Alignment.CenterEnd) { if (badge != null) Badge { Text(badge) } }
        icon()
        Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color.White.copy(alpha = .92f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        VSpace(6.dp)
    }
}

/** Everything about Lotto 6/49 and Lotto Max. */
@Composable
fun LotteryScreen(vm: AppViewModel, me: AppUser, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val myGroups = groups.filter { me.uid in it.memberIds }
    val myPubs = pubs.filter { me.uid in it.memberIds }
    val pending = users.count { it.status == Status.PENDING }

    Page("Lottery", onBack) {
        if (me.isAdmin) {
            item { SectionTitle("Administration") }
            item {
                InfoCard(onClick = { vm.go(Screen.Users) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Users & approvals", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (pending > 0) Badge { Text("$pending pending") }
                    }
                    Muted("Approve registrations, set roles and trusted-user permissions")
                }
            }
            item { Tile("Lottery groups", "Create groups and manage members") { vm.go(Screen.Groups) } }
            item { Tile("Winning numbers history", "Add and edit past draw results") { vm.go(Screen.Winning) } }
            item { Tile("Generate & publish numbers", "Create unique combinations for a group") { vm.go(Screen.Generate) } }
            item { Tile("All publications", "${pubs.size} published so far") { vm.go(Screen.Publications) } }
            item { Tile("Audit trail", "Every generation, publication and change") { vm.go(Screen.Audit) } }
        } else {
            item { Tile("Winning numbers history", "Past draw results") { vm.go(Screen.Winning) } }
        }

        item { SectionTitle("My groups") }
        if (myGroups.isEmpty()) item { Muted("You are not in any group yet.") }
        items(myGroups, key = { "g" + it.id }) { g ->
            InfoCard(onClick = { vm.go(Screen.GroupDetail(g.id)) }) {
                Text(g.name, style = MaterialTheme.typography.titleMedium)
                Muted("${g.memberIds.size} members")
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { SectionTitle("My latest numbers") }
                if (myPubs.size > 3) TextButton(onClick = { vm.go(Screen.Publications) }) { Text("See all") }
            }
        }
        if (myPubs.isEmpty()) item { Muted("No numbers have been published for you yet.") }
        items(myPubs.take(3), key = { "p" + it.id }) { p -> PublicationCard(p, me.uid) { vm.go(Screen.PublicationDetail(p.id)) } }
    }
}

@Composable
private fun Tile(title: String, subtitle: String, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Muted(subtitle)
}

@Composable
fun PublicationCard(p: Publication, myUid: String, onClick: () -> Unit) = InfoCard(onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(p.groupName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Muted(fmt(p.createdAt))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip(p.lotteryDef.name, Color(0xFFDCE6FF))
        Chip(p.statusLabel, if (p.isOpen) Gold else MaterialTheme.colorScheme.primaryContainer)
    }
    val mine = p.assignments.firstOrNull { it.uid == myUid }
    if (mine != null) {
        BallRow(mine.numbers, highlight = true)
        if (p.isOpen) Muted(if (mine.lockedIn) "You locked in these numbers" else "Review your numbers and lock them in")
    } else {
        Muted("${p.assignments.size} members · by ${p.adminName}")
    }
}

@Composable
fun PublicationsScreen(vm: AppViewModel, me: AppUser, onBack: () -> Unit) {
    val pubs by vm.publications.collectAsStateWithLifecycle()
    Page(if (me.isAdmin) "All publications" else "My publications", onBack) {
        if (pubs.isEmpty()) item { Muted("Nothing published yet.") }
        items(pubs, key = { it.id }) { p -> PublicationCard(p, me.uid) { vm.go(Screen.PublicationDetail(p.id)) } }
    }
}

@Composable
fun GroupDetailScreen(vm: AppViewModel, me: AppUser, groupId: String, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val g = groups.firstOrNull { it.id == groupId }
    Page(g?.name ?: "Group", onBack, actions = {
        if (me.isAdmin && g != null) TextButton(onClick = { vm.go(Screen.GroupEdit(g.id)) }) { Text("Edit", color = Color.White) }
    }) {
        if (g == null) { item { Muted("This group is not available.") }; return@Page }
        item {
            InfoCard {
                Text("${g.memberIds.size} members", style = MaterialTheme.typography.titleMedium)
                if (vm.canSeeMembers(me)) {
                    g.memberIds.map { g.memberNames[it] ?: "Unknown" }.sortedBy { it.lowercase() }.forEach { Text("• $it") }
                } else {
                    Muted("Your administrator has not enabled viewing the member list.")
                }
            }
        }
        if (me.isAdmin) item {
            Button(onClick = { vm.draftGroupId = g.id; vm.discardDraft(); vm.go(Screen.Generate) }, modifier = Modifier.fillMaxWidth()) {
                Text("Generate numbers for this group")
            }
        }
        item { SectionTitle("Publications") }
        val list = pubs.filter { it.groupId == g.id }
        if (list.isEmpty()) item { Muted("No publications for this group yet.") }
        items(list, key = { it.id }) { p -> PublicationCard(p, me.uid) { vm.go(Screen.PublicationDetail(p.id)) } }
    }
}

@Composable
fun PublicationDetailScreen(vm: AppViewModel, me: AppUser, pubId: String, onBack: () -> Unit) {
    val pubs by vm.publications.collectAsStateWithLifecycle()
    val p = pubs.firstOrNull { it.id == pubId }
    var editing by remember { mutableStateOf(false) }
    var confirmLock by remember { mutableStateOf<Assignment?>(null) }
    var confirmRelease by remember { mutableStateOf<Assignment?>(null) }
    var confirmFinal by remember { mutableStateOf(false) }

    Page(p?.groupName ?: "Publication", onBack) {
        if (p == null) {
            item { Muted("Loading… If this stays empty, the publication isn't available to you.") }
            return@Page
        }
        item {
            InfoCard {
                Text("Publication ${p.id}", style = MaterialTheme.typography.labelMedium)
                Text(p.groupName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Chip(p.lotteryDef.name, Color(0xFFDCE6FF))
                Muted("Sent ${fmt(p.createdAt)} by ${p.adminName}")
                if (!p.isOpen && p.finalizedAt != null) Muted("Final numbers published ${fmt(p.finalizedAt)} by ${p.finalizedByName}")
                Chip(p.statusLabel, if (p.isOpen) Gold else MaterialTheme.colorScheme.primaryContainer)
            }
        }
        if (me.isAdmin && p.isOpen) item {
            InfoCard(container = MaterialTheme.colorScheme.primaryContainer) {
                Text("Final publication", style = MaterialTheme.typography.titleMedium)
                Muted(
                    if (p.allLockedIn) "Every member has locked in. Lock the round to publish the final numbers. After that nobody can change them."
                    else "${p.lockedCount} of ${p.assignments.size} members have locked in. You can lock in for a member yourself, or release a lock so they can change again."
                )
                Button(enabled = p.allLockedIn && !vm.busy, onClick = { confirmFinal = true }) { Text("Lock & publish final numbers") }
            }
        }
        val mine = p.assignments.firstOrNull { it.uid == me.uid }
        if (mine != null) item {
            InfoCard(container = MaterialTheme.colorScheme.secondaryContainer) {
                Text("Your numbers", style = MaterialTheme.typography.titleMedium)
                BallRow(mine.numbers, size = 40.dp, highlight = true)
                if (mine.modified) {
                    Muted("Changed ${mine.modCount} time(s). Originally generated:")
                    BallRow(mine.originalNumbers, size = 28.dp, muted = true)
                }
                when {
                    !p.isOpen -> Muted("These are your final numbers.")
                    mine.lockedIn -> Muted("You locked in these numbers on ${fmt(mine.lockedAt)}. To change them, ask an administrator to release your lock.")
                    else -> {
                        Muted("Change your numbers as often as you like. When you're happy, lock them in, with or without changes.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = !vm.busy, onClick = { editing = true }) { Text("Change numbers") }
                            Button(enabled = !vm.busy, onClick = { confirmLock = mine }) { Text("Lock in") }
                        }
                    }
                }
            }
        }
        item { SectionTitle("All members") }
        items(p.assignments, key = { it.uid }) { a ->
            InfoCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(a.name + if (a.uid == me.uid) " (you)" else "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (a.modified) Chip("Changed", Gold)
                    if (p.isOpen) Chip(if (a.lockedIn) "Locked in" else "Not confirmed", if (a.lockedIn) MaterialTheme.colorScheme.primaryContainer else Color(0xFFFFD9D6))
                }
                BallRow(a.numbers, highlight = a.uid == me.uid)
                if (a.modified) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Muted("was")
                    BallRow(a.originalNumbers, size = 24.dp, muted = true)
                }
                if (me.isAdmin && p.isOpen) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (a.lockedIn) OutlinedButton(enabled = !vm.busy, onClick = { confirmRelease = a }) { Text("Release lock") }
                    else OutlinedButton(enabled = !vm.busy, onClick = { confirmLock = a }) { Text(if (a.uid == me.uid) "Lock in" else "Lock in for member") }
                }
            }
        }
    }

    if (p == null) return
    val mine = p.assignments.firstOrNull { it.uid == me.uid }
    if (editing && mine != null) ChangeNumbersDialog(
        lottery = p.lotteryDef,
        initial = mine.numbers.toSet(),
        onDismiss = { editing = false },
        onSubmit = { nums, force, onWarn -> vm.changeMyNumbers(p, nums, force, onWarn) { editing = false } },
    )
    confirmLock?.let { a ->
        val self = a.uid == me.uid
        AlertDialog(
            onDismissRequest = { confirmLock = null },
            title = { Text(if (self) "Lock in your numbers?" else "Lock in for ${a.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BallRow(a.numbers, highlight = true)
                    Text(if (self) "After this you can't change them unless an administrator releases your lock." else "${a.name} won't be able to change these unless you release the lock.")
                }
            },
            confirmButton = { TextButton(onClick = { vm.lockIn(p, a); confirmLock = null }) { Text("Lock in") } },
            dismissButton = { TextButton(onClick = { confirmLock = null }) { Text("Cancel") } },
        )
    }
    confirmRelease?.let { a ->
        AlertDialog(
            onDismissRequest = { confirmRelease = null },
            title = { Text("Release ${a.name}'s lock?") },
            text = { Text("${a.name} will be able to change their numbers again and must lock in again before you can publish the final numbers.") },
            confirmButton = { TextButton(onClick = { vm.releaseLock(p, a); confirmRelease = null }) { Text("Release") } },
            dismissButton = { TextButton(onClick = { confirmRelease = null }) { Text("Cancel") } },
        )
    }
    if (confirmFinal) AlertDialog(
        onDismissRequest = { confirmFinal = false },
        title = { Text("Lock & publish final numbers?") },
        text = { Text("Nobody will be able to change these numbers again, and they are saved permanently. Members are notified.") },
        confirmButton = { TextButton(onClick = { confirmFinal = false; vm.finalizePublication(p) }) { Text("Lock & publish") } },
        dismissButton = { TextButton(onClick = { confirmFinal = false }) { Text("Cancel") } },
    )
}

/** Full-width dialog so the whole grid (1–49, or 1–52 for Lotto Max) is always visible. */
@Composable
private fun ChangeNumbersDialog(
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
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Choose your ${lottery.pick} ${lottery.name} numbers", style = MaterialTheme.typography.titleLarge)
                Muted("Pick any ${lottery.pick} numbers from 1 to ${lottery.max}. You can change them again until you lock in.")
                NumberPickerGrid(picked, { picked = it; error = null; warning = null }, max = lottery.pick, top = lottery.max)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val w = warning
                if (w != null) {
                    InfoCard(container = Color(0xFFFFEBB0)) {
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
