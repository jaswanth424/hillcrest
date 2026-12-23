package com.lottogroup.app649.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.Perms
import com.lottogroup.app649.data.Roles
import com.lottogroup.app649.data.Status
import com.lottogroup.app649.data.WinningRecord
import com.lottogroup.app649.domain.NumberGenerator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun statusColor(s: String) = when (s) {
    Status.APPROVED -> Lime
    Status.REJECTED -> Color(0xFFFFE1DE)
    else -> Color.White
}

// ---------------- Users ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsersScreen(vm: AppViewModel, onBack: () -> Unit) {
    val users by vm.users.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(Status.PENDING) }
    val shown = if (filter == "all") users else users.filter { it.status == filter }
    Page("Users and approvals", onBack) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Status.PENDING to "Pending", Status.APPROVED to "Approved", Status.REJECTED to "Rejected", "all" to "All").forEach { (k, label) ->
                    val n = if (k == "all") users.size else users.count { it.status == k }
                    FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text("$label ($n)") })
                }
            }
        }
        if (shown.isEmpty()) item { Muted("No users here.") }
        items(shown, key = { it.uid }) { u ->
            InfoCard(onClick = { vm.go(Screen.UserDetail(u.uid)) }) {
                Text(u.name, style = MaterialTheme.typography.titleMedium)
                Muted(u.email)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(u.status.replaceFirstChar { it.uppercase() }, statusColor(u.status))
                    Chip(Roles.label(u.role))
                }
                if (u.status == Status.PENDING) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.setStatus(u, Status.APPROVED) }) { Text("Approve") }
                    OutlinedButton(onClick = { vm.setStatus(u, Status.REJECTED) }) { Text("Reject") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserDetailScreen(vm: AppViewModel, me: AppUser, uid: String, onBack: () -> Unit) {
    val users by vm.users.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val u = users.firstOrNull { it.uid == uid }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && u != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${u.name} permanently?") },
        text = { Text("${u.name} (${u.email}) will be removed from the app and can't sign in or register again with this account. This can't be undone.") },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; vm.deleteUserPermanently(u) { onBack() } }) {
                Text("Delete permanently", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
    Page("User", onBack, band = {
        if (u == null) PageBand("User")
        else PageBand(u.name, listOf(u.email, u.phone).filter { it.isNotBlank() }.joinToString(", "), "Registered ${fmt(u.createdAt)}")
    }) {
        if (u == null) { item { Muted("User not found.") }; return@Page }
        item { SectionTitle("Registration") }
        item { Chip(u.status.replaceFirstChar { it.uppercase() }, statusColor(u.status)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (u.status != Status.APPROVED) Button(onClick = { vm.setStatus(u, Status.APPROVED) }) { Text("Approve") }
                if (u.status != Status.REJECTED && u.uid != me.uid) OutlinedButton(
                    onClick = { vm.setStatus(u, Status.REJECTED) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(if (u.status == Status.APPROVED) "Revoke access" else "Reject") }
            }
            if (u.status == Status.APPROVED && u.uid != me.uid) Muted("Revoking access also removes the user from all groups.")
        }
        if (u.status == Status.REJECTED && u.uid != me.uid) {
            item { SectionTitle("Remove from the app") }
            item {
                Muted("Deletes ${u.name}'s profile for good. They can't sign in or register again with this account. Their numbers in past publications stay in the history.")
                OutlinedButton(
                    enabled = !vm.busy,
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete user permanently") }
            }
        }
        item { SectionTitle("Role") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Roles.all.forEach { r ->
                    FilterChip(
                        selected = u.role == r,
                        enabled = u.uid != me.uid,
                        onClick = { if (u.role != r) vm.setRole(u, r) },
                        label = { Text(Roles.label(r)) },
                    )
                }
            }
        }
        if (u.role == Roles.TRUSTED) {
            item { SectionTitle("Trusted-user permissions") }
            items(Perms.all, key = { it.first }) { (perm, label) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(label, modifier = Modifier.weight(1f))
                    Switch(checked = u.permissions[perm] == true, onCheckedChange = { vm.setPermission(u, perm, it) })
                }
            }
        }
        item { SectionTitle("Groups") }
        val theirs = groups.filter { u.uid in it.memberIds }
        if (theirs.isEmpty()) item { Muted("Not in any group.") }
        items(theirs, key = { it.id }) { g -> InfoCard(onClick = { vm.go(Screen.GroupDetail(g.id)) }) { Text(g.name) } }
    }
}

// ---------------- Groups ----------------

@Composable
fun GroupsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    Page("Groups", onBack, floating = {
        FloatingActionButton(onClick = { vm.go(Screen.GroupEdit(null)) }) { Icon(Icons.Filled.Add, "New group") }
    }) {
        if (groups.isEmpty()) item { Muted("No groups yet. Tap + to create one.") }
        items(groups, key = { it.id }) { g ->
            InfoCard(onClick = { vm.go(Screen.GroupDetail(g.id)) }) {
                Text(g.name, style = MaterialTheme.typography.titleMedium)
                Muted("${g.memberIds.size} members, created ${day(g.createdAt)}")
            }
        }
    }
}

@Composable
fun GroupEditScreen(vm: AppViewModel, groupId: String?, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val existing = groups.firstOrNull { it.id == groupId }
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var members by remember(existing?.id) { mutableStateOf(existing?.memberIds?.toSet() ?: emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val approved = users.filter { it.isApproved }

    Page(if (existing == null) "New group" else "Edit group", onBack) {
        item {
            OutlinedTextField(name, { name = it }, label = { Text("Group name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            SectionTitle("Members (${members.size})")
            Muted("Only approved users can be added. Up to 8 members (Lotto 6/49) or 7 members (Lotto Max) get completely non-overlapping numbers.")
        }
        items(approved, key = { it.uid }) { u ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // The whole row is one checkbox for TalkBack (name, e-mail, checked or not).
                modifier = Modifier.fillMaxWidth().toggleable(u.uid in members, role = Role.Checkbox) { members = if (it) members + u.uid else members - u.uid },
            ) {
                Checkbox(checked = u.uid in members, onCheckedChange = null)
                Column(Modifier.weight(1f)) {
                    Text(u.name)
                    Muted("${u.email}, ${Roles.label(u.role)}")
                }
            }
        }
        item {
            Button(
                enabled = !vm.busy,
                onClick = { vm.saveGroup(existing?.id, name, members) { onBack() } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save group") }
        }
        if (existing != null) item {
            OutlinedButton(
                onClick = { confirmDelete = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Delete group") }
        }
    }
    if (confirmDelete && existing != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${existing.name}?") },
        text = { Text("The group is removed. Its publications stay in the history.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteGroup(existing) { vm.back(); vm.back() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

// ---------------- Winning numbers ----------------

@Composable
fun WinningScreen(vm: AppViewModel, me: AppUser, onBack: () -> Unit) {
    val all by vm.winning.collectAsStateWithLifecycle()
    val lot = vm.winningLottery
    val ofLottery = remember(all, lot) { all.filter { it.lottery == lot.id } }
    val years = remember(ofLottery) { ofLottery.map { it.drawDate.take(4) }.distinct() }
    val year = vm.winningYear.takeIf { it in years } ?: years.firstOrNull().orEmpty()
    val records = remember(ofLottery, year) { ofLottery.filter { it.drawDate.startsWith(year) } }
    val ball = if (lot.pick > 6) 26.dp else 30.dp
    Page("Past winning numbers", onBack, floating = {
        if (me.isAdmin) FloatingActionButton(onClick = { vm.go(Screen.WinningEdit(null)) }) { Icon(Icons.Filled.Add, "Add draw") }
    }) {
        item { LotteryChoice(lot) { vm.winningLottery = it } }
        item { Muted("${ofLottery.size} ${lot.name} draws recorded${if (years.size > 1) " since ${years.last()}" else ""} (drawn every ${lot.drawDays}). These combinations are never generated again.") }
        if (me.isAdmin) item { CsvImportCard(vm, lot) }
        if (years.size > 1) item { Choice("Year", year, years) { vm.winningYear = it } }
        items(records, key = { it.id }) { r ->
            InfoCard(onClick = if (me.isAdmin) ({ vm.go(Screen.WinningEdit(r.id)) }) else null) {
                Text(drawDay(r.drawDate), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BallRow(r.numbers, size = ball)
                    Text("and bonus", maxLines = 1, softWrap = false, style = MaterialTheme.typography.bodySmall)
                    Ball(r.bonus, size = ball)
                }
                val extras = listOfNotNull(r.goldenBall.takeIf { it.isNotEmpty() }?.let { "Golden Ball $it" }, r.encore.takeIf { it.isNotEmpty() }?.let { "Encore $it" })
                if (extras.isNotEmpty()) Muted(extras.joinToString(", "))
                if (r.maxMillions.isNotEmpty()) {
                    Muted("MAXMILLIONS: ${r.maxMillions.size} set${if (r.maxMillions.size == 1) "" else "s"}")
                    r.maxMillions.forEach { BallRow(it, size = 22.dp, muted = true) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WinningEditScreen(vm: AppViewModel, recordId: String?, onBack: () -> Unit) {
    val records by vm.winning.collectAsStateWithLifecycle()
    val existing = records.firstOrNull { it.id == recordId }
    val lot = existing?.lotteryDef ?: vm.winningLottery
    // MAXMILLIONS sets, one per line ("03 09 17 25 31 44 50").
    var maxMillions by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.maxMillions.orEmpty().joinToString("\n") { set -> set.joinToString(" ") { two(it) } })
    }
    var date by rememberSaveable(existing?.id) { mutableStateOf(existing?.drawDate ?: "") }
    var numbers by remember(existing?.id) { mutableStateOf(existing?.numbers?.toSet() ?: emptySet()) }
    var bonus by rememberSaveable(existing?.id) { mutableStateOf(existing?.bonus?.let(::two) ?: "") }
    var golden by rememberSaveable(existing?.id) { mutableStateOf(existing?.goldenBall ?: "") }
    var encore by rememberSaveable(existing?.id) { mutableStateOf(existing?.encore ?: "") }
    var pickDate by remember { mutableStateOf(false) }
    val utc = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") } }

    Page(if (existing == null) "Add ${lot.name} draw" else "Edit ${lot.name} draw", onBack) {
        item {
            PhotoScanCard(lot) { r ->
                if (r.date.isNotEmpty()) date = r.date
                if (r.numbers.size == lot.pick) numbers = r.numbers.toSet()
                r.bonus?.let { bonus = two(it) }
                if (r.golden.isNotEmpty()) golden = r.golden
                if (r.encore.isNotEmpty()) encore = r.encore
            }
        }
        item { Muted("Or enter the draw by hand:") }
        item {
            OutlinedTextField(
                value = date, onValueChange = { date = it }, label = { Text("Draw date (YYYY-MM-DD)") }, singleLine = true,
                trailingIcon = { IconButton(onClick = { pickDate = true }) { Icon(Icons.Filled.DateRange, "Pick date") } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item { SectionTitle("Winning numbers") }
        item { NumberPickerGrid(numbers, { numbers = it }, max = lot.pick, top = lot.max) }
        item {
            OutlinedTextField(bonus, { bonus = it.filter(Char::isDigit).take(2) }, label = { Text("Bonus number (01–${lot.max})") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        }
        if (lot.goldBall) item {
            OutlinedTextField(
                golden,
                { raw ->
                    // Auto-format to XXXXXXXX-XX
                    val d = raw.filter(Char::isDigit).take(10)
                    golden = if (d.length > 8) d.substring(0, 8) + "-" + d.substring(8) else d
                },
                label = { Text("Golden Ball (XXXXXXXX-XX, blank if unknown)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            OutlinedTextField(encore, { encore = it.filter(Char::isDigit).take(7) }, label = { Text("Encore (7 digits, blank if unknown)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
        }
        if (lot.maxMillions) item {
            OutlinedTextField(
                maxMillions, { maxMillions = it },
                label = { Text("MAXMILLIONS numbers (optional)") },
                supportingText = { Text("One set of ${lot.pick} numbers per line, only on draws that had MAXMILLIONS.") },
                minLines = 2, modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Button(
                enabled = !vm.busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    vm.saveWinning(
                        existing?.takeIf { !it.builtIn }?.id,
                        WinningRecord(
                            "", date.trim(), numbers.sorted(), bonus.toIntOrNull() ?: 0,
                            if (lot.goldBall) golden else "", encore, lot.id,
                            if (lot.maxMillions) maxMillions.lines().filter { it.isNotBlank() }.map { line ->
                                Regex("\\d{1,2}").findAll(line).map { it.value.toInt() }.toList().sorted()
                            } else emptyList(),
                        ),
                    ) { onBack() }
                },
            ) { Text("Save") }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = runCatching { utc.parse(date)?.time }.getOrNull() ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = utc.format(Date(it)) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

// ---------------- Generate & publish ----------------

@Composable
fun GenerateScreen(vm: AppViewModel, onBack: () -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val selected = groups.firstOrNull { it.id == vm.draftGroupId }
    val draft = vm.draft
    val lot = vm.draftLottery
    var confirmPublish by remember { mutableStateOf(false) }

    Page("Generate numbers", onBack) {
        if (draft == null) {
            item {
                SectionTitle("1. Choose the lottery")
                LotteryChoice(lot) { vm.draftLottery = it }
                Muted("${lot.name}: ${lot.pick} numbers from 1 to ${lot.max}, drawn every ${lot.drawDays}.")
            }
            item { SectionTitle("2. Choose a group") }
            if (groups.isEmpty()) item { Muted("Create a group first.") }
            items(groups, key = { it.id }) { g ->
                val eligible = users.count { it.uid in g.memberIds && it.isApproved }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().selectable(vm.draftGroupId == g.id, role = Role.RadioButton) { vm.draftGroupId = g.id },
                ) {
                    RadioButton(selected = vm.draftGroupId == g.id, onClick = null)
                    Column {
                        Text(g.name)
                        Muted("$eligible approved members")
                    }
                }
            }
            item {
                SectionTitle("3. Generate")
                val n = selected?.let { vm.eligibleMembers(it).size } ?: 0
                Muted(
                    when {
                        selected == null -> "Select a group above."
                        n <= lot.exclusiveLimit ->
                            "$n members: every member gets ${lot.pick} numbers and no number is shared between members."
                        else -> "$n members: numbers may repeat between members, but every combination is unique."
                    }
                )
                Muted("Past winning combinations and every combination ever published are excluded.")
            }
            item {
                Button(
                    enabled = selected != null && !vm.busy,
                    onClick = { selected?.let(vm::generate) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Generate ${lot.name} combinations") }
            }
        } else {
            item {
                InfoCard(container = Lime) {
                    Text("Review: ${selected?.name ?: ""}, ${lot.name}", style = MaterialTheme.typography.titleMedium)
                    Muted("Not sent yet. Members see these after you send them for review.")
                }
            }
            items(draft, key = { it.first.uid }) { (u, nums) ->
                InfoCard {
                    Text(u.name, style = MaterialTheme.typography.titleSmall)
                    BallRow(nums)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(enabled = !vm.busy, onClick = { selected?.let(vm::generate) }, modifier = Modifier.weight(1f)) { Text("Regenerate") }
                    OutlinedButton(enabled = !vm.busy, onClick = vm::discardDraft, modifier = Modifier.weight(1f)) { Text("Discard") }
                }
            }
            item {
                Button(enabled = !vm.busy, onClick = { confirmPublish = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Send to members for review")
                }
            }
        }
        item {
            Muted("These combinations are for group organisation and entertainment. Excluding past winners does not improve the odds of any future draw.")
        }
    }

    if (confirmPublish) AlertDialog(
        onDismissRequest = { confirmPublish = false },
        title = { Text("Send to members?") },
        text = { Text("Every member of ${selected?.name ?: "the group"} can review their ${lot.name} numbers, change them as often as they like, and lock them in. When everyone has locked in, you lock the round and publish the final numbers.") },
        confirmButton = { TextButton(onClick = { confirmPublish = false; vm.sendDraftForReview() }) { Text("Send") } },
        dismissButton = { TextButton(onClick = { confirmPublish = false }) { Text("Cancel") } },
    )
}

// ---------------- Audit ----------------

@Composable
fun AuditScreen(vm: AppViewModel, onBack: () -> Unit) {
    val entries by vm.audit.collectAsStateWithLifecycle()
    Page("Audit trail", onBack) {
        if (entries.isEmpty()) item { Muted("No activity yet.") }
        items(entries, key = { it.id }) { e ->
            InfoCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.action.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Muted(fmt(e.at))
                }
                Text(e.details)
                Muted("by ${e.byName}")
            }
        }
    }
}
