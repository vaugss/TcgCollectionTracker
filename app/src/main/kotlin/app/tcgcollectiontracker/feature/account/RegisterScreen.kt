package app.tcgcollectiontracker.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.BuildConfig
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.account.AccountField
import app.tcgcollectiontracker.domain.account.AccountValidation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(onBack: () -> Unit, onDone: () -> Unit, vm: RegisterViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val f = state.form
    val p = state.problems
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.register_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.register_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!BuildConfig.FIREBASE) TestModeNote()
                Spacer(Modifier.height(8.dp))
                AccountTextField(
                    f.name, { v -> vm.edit(AccountField.NAME) { it.copy(name = v) } }, stringResource(R.string.first_name),
                    p[AccountField.NAME], capitalization = KeyboardCapitalization.Words,
                )
                AccountTextField(
                    f.surname, { v -> vm.edit(AccountField.SURNAME) { it.copy(surname = v) } }, stringResource(R.string.surname),
                    p[AccountField.SURNAME], capitalization = KeyboardCapitalization.Words,
                )
                BirthdateField(f.birthdate, { v -> vm.edit(AccountField.BIRTHDATE) { it.copy(birthdate = v) } }, p[AccountField.BIRTHDATE])
                CountryField(f.country, { v -> vm.edit(AccountField.COUNTRY) { it.copy(country = v) } }, p[AccountField.COUNTRY])
                AccountTextField(
                    f.email, { v -> vm.edit(AccountField.EMAIL) { it.copy(email = v) } }, stringResource(R.string.email),
                    p[AccountField.EMAIL], keyboardType = KeyboardType.Email, maxLength = app.tcgcollectiontracker.domain.limits.Limits.EMAIL,
                )
                PasswordField(
                    f.password, { v -> vm.edit(AccountField.PASSWORD) { it.copy(password = v) } }, stringResource(R.string.password),
                    p[AccountField.PASSWORD], hint = pluralStringResource(R.plurals.password_hint, AccountValidation.MIN_PASSWORD, AccountValidation.MIN_PASSWORD),
                )
                PasswordField(
                    f.confirmPassword, { v -> vm.edit(AccountField.CONFIRM_PASSWORD) { it.copy(confirmPassword = v) } },
                    stringResource(R.string.confirm_password), p[AccountField.CONFIRM_PASSWORD], imeAction = ImeAction.Done,
                )
                AuthErrorText(state.error)
                Button(onClick = { vm.register(onDone) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(stringResource(R.string.create_account))
                }
            }
        }
    }
}
