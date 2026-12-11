package app.tcgcollectiontracker.feature.account

import app.tcgcollectiontracker.feature.limitSupportingText
import app.tcgcollectiontracker.feature.limited
import app.tcgcollectiontracker.domain.limits.Limits
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.account.AccountValidation
import app.tcgcollectiontracker.domain.account.AuthError
import app.tcgcollectiontracker.domain.account.FieldProblem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun fieldProblemText(problem: FieldProblem): String = when (problem) {
    FieldProblem.REQUIRED -> stringResource(R.string.error_required)
    FieldProblem.TOO_LONG -> stringResource(R.string.error_too_long)
    FieldProblem.PASSWORD_TOO_LONG -> stringResource(R.string.error_password_long, AccountValidation.MAX_PASSWORD)
    FieldProblem.INVALID_EMAIL -> stringResource(R.string.error_email)
    FieldProblem.PASSWORD_TOO_SHORT -> pluralStringResource(R.plurals.error_password_short, AccountValidation.MIN_PASSWORD, AccountValidation.MIN_PASSWORD)
    FieldProblem.PASSWORD_NEEDS_LETTER_AND_DIGIT -> stringResource(R.string.error_password_mix)
    FieldProblem.PASSWORDS_DIFFER -> stringResource(R.string.error_passwords_differ)
    FieldProblem.BIRTHDATE_IN_FUTURE -> stringResource(R.string.error_birthdate_future)
    FieldProblem.BIRTHDATE_TOO_OLD -> stringResource(R.string.error_birthdate_old)
    FieldProblem.UNKNOWN_COUNTRY -> stringResource(R.string.error_country)
}

@Composable
fun authErrorText(error: AuthError): String = stringResource(
    when (error) {
        AuthError.INVALID_CREDENTIALS -> R.string.auth_error_invalid_credentials
        AuthError.EMAIL_IN_USE -> R.string.auth_error_email_in_use
        AuthError.WEAK_PASSWORD -> R.string.auth_error_weak_password
        AuthError.INVALID_EMAIL -> R.string.auth_error_invalid_email
        AuthError.NETWORK -> R.string.auth_error_network
        AuthError.REQUIRES_RECENT_LOGIN -> R.string.auth_error_recent_login
        AuthError.TOO_MANY_REQUESTS -> R.string.auth_error_too_many
        AuthError.GOOGLE_UNAVAILABLE -> R.string.auth_error_google_unavailable
        AuthError.CANCELLED, AuthError.UNKNOWN -> R.string.auth_error_unknown
    },
)

@Composable
fun AuthErrorText(error: AuthError?, modifier: Modifier = Modifier) {
    if (error == null) return
    Text(authErrorText(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
}

/** A text field that shows its problem underneath, or [hint] when there is none. */
@Composable
fun AccountTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    problem: FieldProblem?,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    imeAction: ImeAction = ImeAction.Next,
    hint: String? = null,
    enabled: Boolean = true,
    maxLength: Int = Limits.PERSON_NAME,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(limited(it, maxLength)) },
        label = { Text(label) },
        isError = problem != null,
        supportingText = (problem?.let { fieldProblemText(it) } ?: hint)?.let { text -> { Text(text) } },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, capitalization = capitalization, imeAction = imeAction),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    problem: FieldProblem?,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next,
    hint: String? = null,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        // Not cleaned (a password is taken as typed), only stopped at the longest allowed.
        onValueChange = { onValueChange(it.take(AccountValidation.MAX_PASSWORD)) },
        label = { Text(label) },
        isError = problem != null,
        supportingText = (problem?.let { fieldProblemText(it) } ?: hint)?.let { text -> { Text(text) } }
            ?: limitSupportingText(value, AccountValidation.MAX_PASSWORD),
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    stringResource(if (visible) R.string.hide_password else R.string.show_password),
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

fun formatDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/** A read-only field that opens [onClick] when tapped (a date or country picker). */
@Composable
private fun PickerField(
    text: String,
    label: String,
    problem: FieldProblem?,
    hint: String?,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            isError = problem != null,
            supportingText = (problem?.let { fieldProblemText(it) } ?: hint)?.let { t -> { Text(t) } },
            trailingIcon = trailing,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // Over the field, but not over its supporting text.
        Box(Modifier.matchParentSize().padding(bottom = 22.dp).clickable(onClick = onClick))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BirthdateField(value: LocalDate?, onPick: (LocalDate) -> Unit, problem: FieldProblem?) {
    var open by rememberSaveable { mutableStateOf(false) }
    val age = value?.let { d -> java.time.Period.between(d, LocalDate.now()).years.takeIf { it >= 0 } }
    PickerField(
        text = value?.let(::formatDate).orEmpty(),
        label = stringResource(R.string.birthdate),
        problem = problem,
        hint = age?.let { pluralStringResource(R.plurals.age_years, it, it) },
        trailing = { Icon(Icons.Default.CalendarMonth, null) },
        onClick = { open = true },
    )
    if (!open) return
    val today = LocalDate.now()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = value?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        initialDisplayedMonthMillis = (value ?: today.minusYears(25)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = (today.year - AccountValidation.MAX_AGE)..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis < today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(
                onClick = {
                    picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                },
                enabled = picker.selectedDateMillis != null,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(picker) }
}

@Composable
fun CountryField(code: String?, onPick: (String) -> Unit, problem: FieldProblem?) {
    var open by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    PickerField(
        text = code?.let { Country(it, Countries.name(it, locale)).let { c -> "${c.flag}  ${c.name}" } }.orEmpty(),
        label = stringResource(R.string.country),
        problem = problem,
        hint = null,
        trailing = { Icon(Icons.Default.ArrowDropDown, null) },
        onClick = { open = true },
    )
    if (open) CountryPickerDialog(onPick = { onPick(it); open = false }, onDismiss = { open = false })
}

@Composable
private fun CountryPickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val all = remember(locale) { Countries.all(locale) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(query, all) {
        val q = query.trim()
        if (q.isEmpty()) all else all.filter { it.name.contains(q, ignoreCase = true) || it.code.equals(q, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_country)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_country)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.code }) { c ->
                        ListItem(
                            leadingContent = { Text(c.flag, style = MaterialTheme.typography.titleLarge) },
                            headlineContent = { Text(c.name) },
                            modifier = Modifier.clickable { onPick(c.code) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
