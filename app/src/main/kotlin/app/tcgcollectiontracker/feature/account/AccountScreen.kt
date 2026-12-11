package app.tcgcollectiontracker.feature.account

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.BuildConfig
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.account.AccountField
import app.tcgcollectiontracker.domain.account.UserProfile
import app.tcgcollectiontracker.feature.SectionLabel
import app.tcgcollectiontracker.feature.account.AccountViewModel.Session

/** Signed out: how to sign in, or carry on without an account. Signed in: the profile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(onBack: () -> Unit, onRegister: () -> Unit, vm: AccountViewModel = hiltViewModel()) {
    val session by vm.session.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.profile_saved)
    LaunchedEffect(state.saved) { if (state.saved) snackbar.showSnackbar(savedText) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.account_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
            when (val s = session) {
                Session.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                Session.SignedOut -> SignIn(state, vm, onRegister = onRegister, onSkip = onBack)
                is Session.SignedIn -> if (state.draft != null) EditProfile(state, vm) else Profile(s.profile, state, vm)
            }
        }
    }
    ResetPasswordDialog(state, vm)
    val toUpload by vm.localToUpload.collectAsStateWithLifecycle()
    if (toUpload > 0) UploadLocalDialog(toUpload, onUpload = vm::uploadLocalCollections, onKeep = vm::keepLocalCollections)
}

@Composable
private fun SignIn(state: AccountViewModel.UiState, vm: AccountViewModel, onRegister: () -> Unit, onSkip: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.sign_in_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!BuildConfig.FIREBASE) TestModeNote()
        Spacer(Modifier.height(8.dp))
        AccountTextField(
            value = state.email, onValueChange = vm::setEmail, label = stringResource(R.string.email),
            problem = state.problems[AccountField.EMAIL], keyboardType = KeyboardType.Email, maxLength = app.tcgcollectiontracker.domain.limits.Limits.EMAIL,
        )
        PasswordField(
            value = state.password, onValueChange = vm::setPassword, label = stringResource(R.string.password),
            problem = state.problems[AccountField.PASSWORD], imeAction = ImeAction.Done,
        )
        TextButton(onClick = vm::openReset, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.forgot_password)) }
        AuthErrorText(state.error)
        Button(onClick = vm::signIn, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sign_in)) }
        OrDivider()
        OutlinedButton(
            onClick = { context.findActivity()?.let(vm::signInWithGoogle) },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("G", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.continue_with_google))
        }
        OutlinedButton(onClick = onRegister, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.create_account)) }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onSkip, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.continue_without_account)) }
        Text(
            stringResource(R.string.without_account_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun TestModeNote() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.test_accounts_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun OrDivider() {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline)
        Text(stringResource(R.string.or), Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun Profile(profile: UserProfile, state: AccountViewModel.UiState, vm: AccountViewModel) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val notSet = stringResource(R.string.not_set)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
                Text(initials(profile), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(listOf(profile.name, profile.surname).filter { it.isNotBlank() }.joinToString(" "), style = MaterialTheme.typography.titleLarge)
                Text(profile.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!BuildConfig.FIREBASE) Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { TestModeNote() }
        if (!profile.isComplete) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.profile_incomplete))
                    TextButton(onClick = vm::startEditing, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.complete_profile)) }
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) { SectionLabel(R.string.profile_section) }
        Detail(stringResource(R.string.first_name), profile.name.ifBlank { notSet })
        Detail(stringResource(R.string.surname), profile.surname.ifBlank { notSet })
        Detail(
            stringResource(R.string.birthdate),
            profile.birthdate?.let { d -> formatDate(d) + " · " + pluralStringResource(R.plurals.age_years, profile.age() ?: 0, profile.age() ?: 0) } ?: notSet,
        )
        Detail(
            stringResource(R.string.country),
            profile.country?.let { Country(it, Countries.name(it, locale)) }?.let { "${it.flag}  ${it.name}" } ?: notSet,
        )
        Detail(stringResource(R.string.email), profile.email)
        val syncStatus by vm.syncStatus.collectAsStateWithLifecycle()
        SyncSection(syncStatus, onSyncNow = vm::syncNow, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        AuthErrorText(state.error, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = vm::startEditing, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.edit_profile))
            }
            OutlinedButton(onClick = { vm.signOut(context) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.Logout, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.sign_out))
            }
            TextButton(
                onClick = { vm.askDelete(true) },
                enabled = !state.busy,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.DeleteForever, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.delete_account))
            }
        }
    }
    if (state.confirmDelete) {
        AlertDialog(
            onDismissRequest = { vm.askDelete(false) },
            title = { Text(stringResource(R.string.delete_account_title)) },
            text = { Text(stringResource(R.string.delete_account_text)) },
            confirmButton = {
                TextButton(
                    onClick = { vm.deleteAccount(context) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { vm.askDelete(false) }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Detail(label: String, value: String) {
    ListItem(
        overlineContent = { Text(label) },
        headlineContent = { Text(value) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline)
}

private fun initials(p: UserProfile) =
    listOf(p.name, p.surname).mapNotNull { it.trim().firstOrNull()?.uppercaseChar() }.joinToString("").ifEmpty { p.email.take(1).uppercase() }

@Composable
private fun EditProfile(state: AccountViewModel.UiState, vm: AccountViewModel) {
    val d = state.draft ?: return
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.edit_profile), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        AccountTextField(
            d.name, { v -> vm.editDraft { it.copy(name = v) } }, stringResource(R.string.first_name),
            state.problems[AccountField.NAME], capitalization = KeyboardCapitalization.Words,
        )
        AccountTextField(
            d.surname, { v -> vm.editDraft { it.copy(surname = v) } }, stringResource(R.string.surname),
            state.problems[AccountField.SURNAME], capitalization = KeyboardCapitalization.Words,
        )
        BirthdateField(d.birthdate, { v -> vm.editDraft { it.copy(birthdate = v) } }, state.problems[AccountField.BIRTHDATE])
        CountryField(d.country, { v -> vm.editDraft { it.copy(country = v) } }, state.problems[AccountField.COUNTRY])
        AuthErrorText(state.error)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::cancelEditing, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.cancel)) }
            Button(onClick = vm::saveProfile, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
private fun ResetPasswordDialog(state: AccountViewModel.UiState, vm: AccountViewModel) {
    val email = state.resetEmail ?: return
    val sentTo = state.resetSentTo
    AlertDialog(
        onDismissRequest = vm::closeReset,
        title = { Text(stringResource(R.string.reset_title)) },
        text = {
            if (sentTo != null) Text(stringResource(R.string.reset_sent, sentTo))
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.reset_text))
                AccountTextField(
                    email, vm::setResetEmail, stringResource(R.string.email), state.resetProblem,
                    keyboardType = KeyboardType.Email, maxLength = app.tcgcollectiontracker.domain.limits.Limits.EMAIL, imeAction = ImeAction.Send,
                )
                AuthErrorText(state.error)
            }
        },
        confirmButton = {
            if (sentTo != null) TextButton(onClick = vm::closeReset) { Text(stringResource(R.string.ok)) }
            else TextButton(onClick = vm::sendReset, enabled = !state.busy) { Text(stringResource(R.string.reset_send)) }
        },
        dismissButton = { if (sentTo == null) TextButton(onClick = vm::closeReset) { Text(stringResource(R.string.cancel)) } },
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
