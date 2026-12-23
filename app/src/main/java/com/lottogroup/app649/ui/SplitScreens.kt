package com.lottogroup.app649.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lottogroup.app649.domain.SplitBill
import com.lottogroup.app649.domain.SplitLogic
import com.lottogroup.app649.domain.SplitPerson
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency

/** Web address used in QR codes, so a friend without the app can still join in a browser. */
private const val WEB_JOIN = "https://lottogroup649-76726.web.app/#/split/join/"

private val OkBg = Lime
private val WarnBg = Color.White
private val BadBg = Color(0xFFFFE1DE)
private val PlainBg = Tint

// ---------------------------------------------------------------- helpers

internal fun money(cents: Long, currency: String): String = runCatching {
    NumberFormat.getCurrencyInstance(java.util.Locale.CANADA).apply { this.currency = Currency.getInstance(currency) }.format(cents / 100.0)
}.getOrElse { "%.2f".format(cents / 100.0) }

private fun sumBy(list: List<Pair<String, Long>>): String =
    list.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.filterValues { it > 0 }
        .map { (cur, v) -> money(v, cur) }.joinToString(" + ").ifEmpty { money(0, "CAD") }

private fun showDate(d: String) = runCatching { LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")) }.getOrDefault(d)
private fun showTime(t: String) = runCatching { LocalTime.parse(t).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) }.getOrDefault(t)
internal fun whenText(b: SplitBill) = listOf(showDate(b.date), showTime(b.time)).filter { it.isNotEmpty() }.joinToString(", ")

/** What I owe and what I'm owed. */
internal fun splitTotals(split: SplitState): Pair<String, String> {
    val bills = split.myBills
    val owe = bills.filter { it.bill.payerId != split.uid }.mapNotNull { o ->
        o.of(split.uid)?.takeIf { it.s.status != "settled" }?.let { o.bill.currency to it.cents }
    }
    return sumBy(owe) to sumBy(bills.filter { it.bill.payerId == split.uid }.map { it.bill.currency to it.shares.outstanding })
}

@Composable
private fun Avatar(split: SplitState, id: String, name: String, size: Dp = 38.dp) {
    val hue = remember(id) { split.hueOf(id) }
    Box(
        Modifier.size(size).background(
            Brush.linearGradient(listOf(Color.hsv(hue, .75f, .62f), Color.hsv((hue + 70) % 360, .75f, .42f))), CircleShape,
        ),
        contentAlignment = Alignment.Center,
    ) { Text(SplitLogic.initials(name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = with(LocalDensity.current) { (size * .36f).toSp() }) }
}

// ---------------------------------------------------------------- home

@Composable
fun SplitHomeScreen(vm: AppViewModel, onBack: () -> Unit) {
    val split = vm.split
    val bills = split.myBills
    val todo = split.toConfirm
    val (owe, owed) = splitTotals(split)

    Page("SplitBill", onBack, brand = "SplitBill", band = {
        CourtHeader {
            CourtTitle("SplitBill")
            Row(Modifier.height(IntrinsicSize.Min).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Score("You owe", owe, Modifier.weight(1f))
                // the net
                Row(Modifier.fillMaxHeight().background(Color(0xFF64748B))) {
                    Box(Modifier.fillMaxHeight().width(3.dp).background(Color.White))
                    Box(Modifier.width(4.dp))
                    Box(Modifier.fillMaxHeight().width(3.dp).background(Color.White))
                }
                Score("You're owed", owed, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CourtButton("New split", lime = true) { vm.go(Screen.SplitNew) }
                CourtButton("Join with code") { vm.go(Screen.SplitJoin(null)) }
            }
        }
    }) {
        items(todo, key = { (o, m) -> "t" + SplitLogic.splitId(o.bill.code, m.s.uid) }) { (o, m) ->
            InfoCard(container = Lime) {
                Text("${m.s.name} says they paid you ${money(m.cents, o.bill.currency)}", style = MaterialTheme.typography.titleMedium)
                Text("${o.bill.shop}, ${whenText(o.bill)}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { split.confirm(o.bill.code, m.s.uid) }) { Text("Accept payment") }
                    OutlinedButton(onClick = { split.decline(o.bill.code, m.s.uid) }, line = Ink) { Text("Not received") }
                }
            }
        }
        item { SectionTitle("Your splits") }
        if (bills.isEmpty()) item {
            Muted(if (split.allLoaded) "No splits yet. Start one after you pay at the counter, or join a friend's split with their QR code." else "Loading…")
        }
        items(bills, key = { it.bill.code }) { o -> BillRow(split, o) { vm.go(Screen.SplitDetail(o.bill.code)) } }
    }
}

@Composable
private fun Score(label: String, amount: String, modifier: Modifier) = Column(modifier) {
    Text(label)
    Text(amount, style = if (amount.length > 9) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displayMedium)
}

@Composable
private fun BillRow(split: SplitState, o: SplitState.Open, onClick: () -> Unit) {
    val b = o.bill
    val c = o.shares
    val isPayer = b.payerId == split.uid
    val my = o.of(split.uid)
    val (side, cents) = when {
        isPayer && !b.locked -> "Still open" to b.totalCents
        isPayer && c.outstanding > 0 -> "You're owed" to c.outstanding
        isPayer -> "Settled" to b.totalCents
        my?.s?.status == "settled" -> "Settled" to my.cents
        my?.s?.status == "requested" -> "Being checked" to my.cents
        else -> (if (b.locked) "You owe" else "Your share so far") to (my?.cents ?: 0L)
    }
    Column(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        HorizontalDivider(color = Rule)
        Row(Modifier.padding(top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(b.shop, style = MaterialTheme.typography.titleMedium)
                Muted("${whenText(b)}, ${if (isPayer) "you" else o.payerName} paid ${money(b.totalCents, b.currency)}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (b.locked) {
                        Dots(c.settled.size, c.guests.size)
                        Text(if (c.guests.isNotEmpty() && c.settled.size == c.guests.size) "Everyone paid" else "${c.settled.size} of ${c.guests.size} paid")
                    } else Text("${c.members.size} ${if (c.members.size == 1) "person" else "people"} so far")
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Muted(side)
                Text(money(cents, b.currency), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

// ---------------------------------------------------------------- new split

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitNewScreen(vm: AppViewModel, onBack: () -> Unit) {
    val split = vm.split
    val d = split.draft
    LaunchedEffect(d) { d.fillNow() }
    val shop = SplitLogic.SHOPS.firstOrNull { it.name == d.pick }

    Page("New split", onBack, brand = "SplitBill") {
        item {
            var status by remember { mutableStateOf<String?>(null) }
            InfoCard {
                Text("Scan the bill photo (optional)", fontWeight = FontWeight.SemiBold)
                Muted("The photo is read on this phone and thrown away. It is never uploaded.")
                PhotoButtons { uri ->
                    status = "Reading the receipt…"
                    status = try {
                        val r = SplitLogic.parseReceipt(recognizeText(vm.getApplication(), uri))
                        if (r.foundAny) {
                            val known = SplitLogic.shopFromReceipt(r)
                            if (known != null) d.pick = known.name
                            else if (r.shop.isNotEmpty() || r.location.isNotEmpty()) {
                                d.pick = ""
                                if (r.shop.isNotEmpty()) d.shop = r.shop
                                if (r.location.isNotEmpty()) d.location = r.location
                            }
                            if (r.date.isNotEmpty()) d.date = r.date
                            if (r.time.isNotEmpty()) d.time = r.time
                            if (r.totalCents > 0) d.total = "%d.%02d".format(r.totalCents / 100, r.totalCents % 100)
                            if (r.currency.isNotEmpty()) d.currency = r.currency
                            "Receipt read and photo discarded. Please check the details below."
                        } else "Could not read that photo. Please type the details."
                    } catch (e: Exception) {
                        "Could not read that photo. Please type the details."
                    }
                }
                status?.let { Muted(it) }
            }
        }
        item {
            InfoCard {
                Choice("Coffee shop", shop?.name ?: "Other", SplitLogic.SHOPS.map { it.name } + "Other") { d.pick = if (it == "Other") "" else it }
                if (shop != null) Muted(shop.location)
                NearbyShops { d.pick = ""; d.shop = it.name; d.location = it.location }
                if (shop == null) {
                    OutlinedTextField(d.shop, { d.shop = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Shop name") }, singleLine = true)
                    OutlinedTextField(d.location, { d.location = it.take(160) }, Modifier.fillMaxWidth(), label = { Text("Location") }, singleLine = true)
                }
                val context = LocalContext.current
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1.4f), onClick = {
                        val x = runCatching { LocalDate.parse(d.date) }.getOrDefault(LocalDate.now())
                        DatePickerDialog(context, { _, y, m, day -> d.date = LocalDate.of(y, m + 1, day).toString() }, x.year, x.monthValue - 1, x.dayOfMonth).show()
                    }) { Text(showDate(d.date), maxLines = 1, softWrap = false) }
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                        val x = runCatching { LocalTime.parse(d.time) }.getOrDefault(LocalTime.now())
                        TimePickerDialog(context, { _, h, m -> d.time = "${two(h)}:${two(m)}" }, x.hour, x.minute, DateFormat.is24HourFormat(context)).show()
                    }) { Text(showTime(d.time), maxLines = 1, softWrap = false) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(d.total, { d.total = it.take(12) }, Modifier.weight(1.4f), label = { Text("Bill total") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Box(Modifier.weight(1f)) { Choice("Currency", d.currency, SplitLogic.CURRENCIES) { d.currency = it } }
                }
            }
        }
        item {
            InfoCard {
                Text("Friends with you (optional)", fontWeight = FontWeight.SemiBold)
                if (d.friends.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.friends.toList().forEach { p ->
                        InputChip(selected = true, onClick = { d.friends.removeAll { it.id == p.id } }, label = { Text(p.name) },
                            trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove ${p.name}", Modifier.size(16.dp)) })
                    }
                }
                PeoplePicker(split, isOn = { id -> d.friends.any { it.id == id } }) { p, on ->
                    d.friends.removeAll { it.id == p.id }
                    if (on) d.friends += p
                }
                Muted("You can also let friends scan a QR code after you create the split. You're counted automatically.")
            }
        }
        item {
            Button(enabled = !split.creating, modifier = Modifier.fillMaxWidth(), onClick = {
                split.create { code -> vm.replaceTop(Screen.SplitDetail(code), only = Screen.SplitNew) }
            }) { Text(if (split.creating) "Creating…" else "Create split") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Choice(label: String, value: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(value, {}, Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable), readOnly = true, singleLine = true,
            label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { DropdownMenuItem(text = { Text(it) }, onClick = { onPick(it); open = false }) }
        }
    }
}

/** Search box + circles of everyone approved, plus names typed in for friends without an account. */
@Composable
private fun PeoplePicker(split: SplitState, isOn: (String) -> Boolean, toggle: (SplitPerson, Boolean) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val all = split.ranked(q)
    val exact = split.named(q)
    fun addNew() {
        if (q.isBlank() || adding) return
        adding = true
        split.newPerson(q) { toggle(it, true); q = "" }
        adding = false
    }
    OutlinedTextField(
        q, { q = it.take(30) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search or add, e.g. Sam Lee") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            val p = exact ?: all.firstOrNull()
            if (q.isBlank()) defaultKeyboardAction(ImeAction.Done)
            else if (p == null) addNew()
            else { if (!isOn(p.id)) toggle(p, true); q = "" }
        }),
    )
    if (q.isNotBlank() && exact == null) OutlinedButton(onClick = ::addNew, Modifier.fillMaxWidth()) { Text("Add “${q.trim()}” as a friend without an account") }
    if (all.isEmpty()) Muted(if (q.isNotBlank()) "Nobody with that name yet." else "Nobody else is here yet. Type a name to add a friend.")
    all.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { p ->
                val on = isOn(p.id)
                Column(
                    Modifier.weight(1f).toggleable(on, role = Role.Checkbox) { toggle(p, it) }.padding(vertical = 6.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Box(Modifier.border(2.dp, if (on) Green else Color.Transparent, CircleShape).padding(4.dp)) { Avatar(split, p.id, p.name, 46.dp) }
                        if (on) Box(Modifier.align(Alignment.BottomEnd).size(20.dp).background(Green, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(14.dp), tint = Color.White)
                        }
                    }
                    Text(p.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.Bold else null)
                    Text(if (p.count > 0) "${p.count} ${if (p.count == 1) "split" else "splits"}" else "New", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            repeat(4 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

// ---------------------------------------------------------------- one split

@Composable
fun SplitDetailScreen(vm: AppViewModel, code: String, onBack: () -> Unit) {
    val split = vm.split
    LaunchedEffect(code, split.uid) { split.watch(code) }
    val o = split.open(code)
    val mine = o?.of(split.uid)
    val isPayer = o != null && o.bill.payerId == split.uid
    // Not on this split (any more): offer to join instead.
    LaunchedEffect(o != null && !isPayer && mine == null && !split.joining) {
        if (o != null && !isPayer && mine == null && !split.joining) vm.replaceTop(Screen.SplitJoin(code), only = Screen.SplitDetail(code))
    }
    var confirmDelete by remember { mutableStateOf(false) }

    Page("Split", onBack, brand = "SplitBill", band = {
        if (o == null) PageBand("Split") else CourtHeader {
            val b = o.bill
            val c = o.shares
            val n = c.members.size
            val low = c.members.minOfOrNull { it.cents } ?: b.totalCents
            CourtTitle(b.shop)
            Text(listOf(b.location, whenText(b)).filter { it.isNotEmpty() }.joinToString(", "))
            Text(money(b.totalCents, b.currency), style = MaterialTheme.typography.displayMedium)
            Text("Paid by ${o.payerName}. " + if (n == 1) "1 person so far." else "$n people, ${if (c.members.any { it.cents != low }) "about " else ""}${money(low, b.currency)} each.")
            if (b.locked) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Dots(c.settled.size, c.guests.size)
                Text("${c.settled.size} of ${c.guests.size} paid, ${money(c.outstanding, b.currency)} still owed")
            } else Text("Still open. Amounts can change until the payer finalizes.")
        }
    }) {
        if (o == null) { item { InfoCard { Muted(lookupText(split, code, "This split does not exist (any more). Check the code.")) } }; return@Page }
        val b = o.bill
        val c = o.shares
        if (isPayer && !b.locked) item { QrCard(split, code) }
        item { SectionTitle("Who was there") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { c.members.forEach { m -> HorizontalDivider(color = Rule); MemberRow(split, o, m, isPayer) } }
        }
        if (isPayer && !b.locked) {
            item {
                InfoCard {
                    Text("Add friends", fontWeight = FontWeight.SemiBold)
                    PeoplePicker(split, isOn = { id -> c.members.any { it.s.uid == id } }) { p, on -> if (on) split.add(code, p) else split.remove(code, p.id) }
                }
            }
            item {
                InfoCard {
                    Muted("When everyone who was there has joined, finalize the split. The amounts lock and friends can settle up.")
                    Button(onClick = { split.setLocked(code, true) }, Modifier.fillMaxWidth()) { Text("Finalize split") }
                }
            }
        }
        if (isPayer && b.locked) item {
            OutlinedButton(enabled = c.guests.all { it.s.status == "owes" }, onClick = { split.setLocked(code, false) }, modifier = Modifier.fillMaxWidth()) {
                Text("Reopen split (add or remove people)")
            }
        }
        if (isPayer) item {
            TextButton(onClick = { confirmDelete = true }, Modifier.fillMaxWidth()) { Text("Delete this split", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this split?") },
        text = { Text("It is deleted for everyone on it. This can't be undone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; split.delete(code) { vm.closeIf(Screen.SplitDetail(code)) } }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

private fun lookupText(split: SplitState, code: String, missing: String) = when (split.lookup[code]) {
    SplitState.Lookup.MISSING -> missing
    SplitState.Lookup.ERROR -> "This split can't be loaded right now."
    else -> "Loading…"
}

@Composable
private fun QrCard(split: SplitState, code: String) {
    val link = WEB_JOIN + code
    val qr = remember(link) { qrImage(link) }
    val clipboard = LocalClipboardManager.current
    InfoCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Image(qr, contentDescription = "QR code to join this split", Modifier.size(220.dp).background(Color.White), filterQuality = FilterQuality.None)
            Text(code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = 6.sp)
            Text(
                "Friends open SplitBill, tap Join with code and scan this QR or type the code. Scanning with the phone's camera opens the website instead.",
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(link)); split.say("Invite link copied.") }) { Text("Copy invite link") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.MemberRow(split: SplitState, o: SplitState.Open, m: SplitLogic.Share, isPayer: Boolean) {
    val s = m.s
    val b = o.bill
    val isMe = s.uid == split.uid
    val (label, color) = when {
        s.isPayer -> "Paid the bill" to OkBg
        s.status == "settled" -> "Settled" to OkBg
        s.status == "requested" -> (if (isPayer) "Says paid" else "Awaiting confirm") to WarnBg
        s.declinedAt > 0 -> "Not confirmed" to BadBg
        else -> (if (b.locked) "Owes" else "Joined") to PlainBg
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(split, s.uid, s.name)
        Column(Modifier.weight(1f)) {
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s.name) }
                if (isMe) append(" (you)")
            })
            Muted(if (s.isPayer) "Organizer" else if (s.manual || s.added) "Added by payer" else "Joined with code")
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money(m.cents, b.currency), style = MaterialTheme.typography.titleLarge)
            Chip(label, color)
        }
    }
    if (s.isPayer || (!isMe && !isPayer)) return
    FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isMe) when {
            !b.locked -> Muted("Waiting for the payer to finalize")
            s.status == "owes" -> Button(onClick = { split.request(b.code) }) { Text("Settled up") }
            s.status == "requested" -> OutlinedButton(onClick = { split.undo(b.code) }) { Text("Undo") }
        } else when {
            !b.locked -> TextButton(onClick = { split.remove(b.code, s.uid) }) { Text("Remove") }
            s.status == "requested" -> {
                Button(onClick = { split.confirm(b.code, s.uid) }) { Text("Accept") }
                OutlinedButton(onClick = { split.decline(b.code, s.uid) }) { Text("Not received") }
            }
            s.status == "owes" -> OutlinedButton(onClick = { split.confirm(b.code, s.uid) }) { Text("Mark paid") }
            s.status == "settled" -> OutlinedButton(onClick = { split.reopenPay(b.code, s.uid) }) { Text("Undo") }
        }
    }
}

// ---------------------------------------------------------------- join

@Composable
fun SplitJoinScreen(vm: AppViewModel, code: String?, onBack: () -> Unit) =
    if (code == null) EnterCode(vm, onBack) else ConfirmJoin(vm, code, onBack)

@Composable
private fun EnterCode(vm: AppViewModel, onBack: () -> Unit) {
    val split = vm.split
    var typed by rememberSaveable { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    fun find(text: String) {
        val c = SplitLogic.parseCode(text)
        if (c == null) split.say("That doesn't look like a SplitBill code or QR.") else vm.go(Screen.SplitJoin(c))
    }
    Page("Join a split", onBack, brand = "SplitBill") {
        item {
            InfoCard {
                Text("Scan the QR code", fontWeight = FontWeight.SemiBold)
                Muted("Take a photo of the QR code on your friend's screen. The photo isn't uploaded or kept.")
                PhotoButtons { uri ->
                    status = "Looking for a QR code…"
                    val text = runCatching { readQr(vm.getApplication(), uri) }.getOrNull()
                    status = if (text == null) "No QR code found in that photo. Try closer, or type the code." else null
                    if (text != null) find(text)
                }
                status?.let { Muted(it) }
            }
        }
        item {
            InfoCard {
                Text("Or type the 6-character code", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(typed, { typed = it.uppercase().take(80) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("ABC234") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { find(typed) }))
                    Button(onClick = { find(typed) }) { Text("Find") }
                }
            }
        }
    }
}

@Composable
private fun ConfirmJoin(vm: AppViewModel, code: String, onBack: () -> Unit) {
    val split = vm.split
    LaunchedEffect(code, split.uid) { split.watch(code) }
    val o = split.open(code)
    val joined = o?.of(split.uid) != null && !split.joining
    LaunchedEffect(joined) { if (joined) vm.replaceTop(Screen.SplitDetail(code), only = Screen.SplitJoin(code)) }
    Page("Join a split", onBack, brand = "SplitBill") {
        if (o == null) {
            item { InfoCard { Muted(lookupText(split, code, "No split found for code $code.")) } }
            item { OutlinedButton(onClick = onBack) { Text("Try another code") } }
            return@Page
        }
        val b = o.bill
        val n = o.shares.members.size
        item {
            InfoCard {
                Text(b.shop, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (b.location.isNotEmpty()) Muted(b.location)
                Muted(whenText(b))
                Text(money(b.totalCents, b.currency), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Muted("Paid by ${o.payerName}. ${if (n == 1) "1 person is" else "$n people are"} in so far. If you join, each pays about ${money(b.totalCents / (n + 1), b.currency)}.")
            }
        }
        item {
            if (b.locked) InfoCard { Muted("This split is already finalized. Ask ${o.payerName} to reopen it.") }
            else Button(enabled = !split.joining, modifier = Modifier.fillMaxWidth(), onClick = { split.join(code) {} }) { Text("Accept split") }
        }
    }
}
