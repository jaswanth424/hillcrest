package com.lottogroup.app649.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lottogroup.app649.data.AppUser
import com.lottogroup.app649.data.Status

@Composable
fun AppRoot(vm: AppViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, contentWindowInsets = WindowInsets(0)) { pad ->
      Column(Modifier.fillMaxSize().padding(pad)) {
        // Android 15+ draws edge-to-edge: paint the status bar area green so its white icons stay readable.
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Court))
        Box(Modifier.fillMaxWidth().weight(1f).consumeWindowInsets(WindowInsets.statusBars)) {
            when (val s = session) {
                Session.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                Session.NoFirebase -> SetupScreen()
                Session.SignedOut -> AuthScreen(vm)
                Session.Removed -> CenterMessage(
                    "Account removed",
                    "An administrator removed this account from Lotto Group 6/49. Contact your group administrator if you think this is a mistake.",
                ) { OutlinedButton(onClick = vm::signOut) { Text("Sign out") } }
                is Session.ProfileMissing -> CenterMessage(
                    "Finishing your profile…",
                    "If this screen stays, your registration did not complete. Sign out and register again.",
                ) { OutlinedButton(onClick = vm::signOut) { Text("Sign out") } }
                is Session.Ready -> when (s.user.status) {
                    Status.APPROVED -> MainNav(vm, s.user)
                    Status.REJECTED -> CenterMessage(
                        "Registration not approved",
                        "An administrator rejected this registration. Contact your group administrator if this is a mistake.",
                    ) { OutlinedButton(onClick = vm::signOut) { Text("Sign out") } }
                    else -> CenterMessage(
                        "Waiting for approval",
                        "Thanks for registering, ${s.user.name}. An administrator must approve your account before you can join lottery groups. This screen updates automatically.",
                    ) { OutlinedButton(onClick = vm::signOut) { Text("Sign out") } }
                }
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
      }
    }

    vm.alert?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.alert = null },
            confirmButton = { TextButton(onClick = { vm.alert = null }) { Text("OK") } },
            title = { Text("Attention") },
            text = { Text(msg) },
        )
    }
}

@Composable
private fun MainNav(vm: AppViewModel, me: AppUser) {
    BackHandler(enabled = vm.backStack.size > 1) { vm.back() }
    val back: () -> Unit = { vm.back() }
    when (val s = vm.current) {
        Screen.Home -> HomeScreen(vm, me)
        Screen.Lottery -> LotteryScreen(vm, me, back)
        Screen.SplitHome -> SplitHomeScreen(vm, back)
        Screen.SplitNew -> SplitNewScreen(vm, back)
        is Screen.SplitDetail -> SplitDetailScreen(vm, s.code, back)
        is Screen.SplitJoin -> SplitJoinScreen(vm, s.code, back)
        Screen.Publications -> PublicationsScreen(vm, me, back)
        is Screen.PublicationDetail -> PublicationDetailScreen(vm, me, s.pubId, back)
        is Screen.GroupDetail -> GroupDetailScreen(vm, me, s.groupId, back)
        Screen.Winning -> WinningScreen(vm, me, back)
        // Admin-only screens
        Screen.Users -> if (me.isAdmin) UsersScreen(vm, back) else NotAllowed(back)
        is Screen.UserDetail -> if (me.isAdmin) UserDetailScreen(vm, me, s.uid, back) else NotAllowed(back)
        Screen.Groups -> if (me.isAdmin) GroupsScreen(vm, back) else NotAllowed(back)
        is Screen.GroupEdit -> if (me.isAdmin) GroupEditScreen(vm, s.groupId, back) else NotAllowed(back)
        is Screen.WinningEdit -> if (me.isAdmin) WinningEditScreen(vm, s.recordId, back) else NotAllowed(back)
        Screen.Generate -> if (me.isAdmin) GenerateScreen(vm, back) else NotAllowed(back)
        Screen.Audit -> if (me.isAdmin) AuditScreen(vm, back) else NotAllowed(back)
    }
}

@Composable
private fun NotAllowed(onBack: () -> Unit) = Page("Not available", onBack) {
    item { Muted("You don't have permission to open this page.") }
}

@Composable
private fun CenterMessage(title: String, body: String, action: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        VSpace(12.dp)
        Text(body, textAlign = TextAlign.Center)
        VSpace(24.dp)
        action()
    }
}

@Composable
private fun SetupScreen() = CenterMessage(
    "Firebase not configured",
    "Add app/google-services.json from your Firebase project (Project settings → Your apps → Android app " +
        "com.lottogroup.app649) and rebuild. See README.md for the full setup.",
) {}

@Composable
private fun AuthScreen(vm: AppViewModel) {
    var registering by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        VSpace(24.dp)
        CourtBanner()
        Text("Lotto Group 6/49", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Court)
        Muted(if (registering) "Create an account. An administrator will approve it." else "Sign in to see your group's numbers.")
        if (vm.signedOutElsewhere) {
            InfoCard {
                Text("You were signed out", fontWeight = FontWeight.Bold)
                Muted("Your account signed in on another device. Only one device can be signed in at a time. Sign in again to use this one.")
            }
        }
        VSpace(8.dp)

        if (registering) {
            OutlinedTextField(name, { name = it }, label = { Text("Full name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(phone, { phone = it }, label = { Text("Phone (optional)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(email, { email = it }, label = { Text("E-mail") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { ShowHideButton(showPassword) { showPassword = !showPassword } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        if (registering) {
            OutlinedTextField(confirm, { confirm = it }, label = { Text("Confirm password") }, singleLine = true,
                visualTransformation = if (showConfirm) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { ShowHideButton(showConfirm) { showConfirm = !showConfirm } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Button(
            enabled = !vm.busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                error = when {
                    !email.contains("@") -> "Enter a valid e-mail."
                    password.length < 6 -> "Password must be at least 6 characters."
                    registering && name.isBlank() -> "Enter your name."
                    registering && password != confirm -> "Passwords don't match."
                    else -> null
                }
                if (error == null) {
                    if (registering) vm.register(name, email, phone, password) else vm.signIn(email, password)
                }
            },
        ) { Text(if (registering) "Register" else "Sign in") }

        TextButton(onClick = { registering = !registering; error = null }) {
            Text(if (registering) "Already registered? Sign in" else "New here? Register")
        }
        if (!registering) TextButton(onClick = {
            if (email.contains("@")) vm.resetPassword(email) else error = "Enter your e-mail first."
        }) { Text("Forgot password?") }

        VSpace(16.dp)
        Text(
            "For group organisation and entertainment only. Avoiding past winning combinations does not change the odds of any future draw.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** "Show" / "Hide" toggle shown inside a password field. */
@Composable
private fun ShowHideButton(visible: Boolean, onToggle: () -> Unit) {
    TextButton(
        onClick = onToggle,
        modifier = Modifier.semantics { contentDescription = if (visible) "Hide password" else "Show password" },
    ) { Text(if (visible) "Hide" else "Show") }
}
