package com.bekti.portl.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bekti.portl.R
import com.bekti.portl.data.Profile
import com.bekti.portl.data.ProfileValidation
import com.bekti.portl.data.Transport
import com.bekti.portl.data.defaultResolver
import com.bekti.portl.ui.components.ConfirmDialog
import com.bekti.portl.ui.components.TooltipIconButton
import kotlinx.coroutines.launch

/** Adds or edits a server. [initial] is null for a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileFormScreen(
    initial: Profile?,
    onSave: suspend (Profile) -> Boolean,
    onDelete: (suspend (Profile) -> Boolean)?,
    onBack: (() -> Unit)?,
    onDirty: (Boolean) -> Unit = {}
) {
    val creating = initial == null
    // The id and defaults stay with the form across recomposition; only a new profile gets a new id.
    val draftId = rememberSaveable { initial?.id ?: java.util.UUID.randomUUID().toString() }
    val base = remember(initial, draftId) { initial ?: Profile(id = draftId, name = "") }
    var name by rememberSaveable { mutableStateOf(base.name) }
    var domain by rememberSaveable { mutableStateOf(base.domain) }
    var publicKey by rememberSaveable { mutableStateOf(base.publicKey) }
    var resolver by rememberSaveable { mutableStateOf(base.resolver) }
    var transport by rememberSaveable { mutableStateOf(base.transport) }
    var useNetworkDns by rememberSaveable { mutableStateOf(base.useNetworkDns) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val dirty =
        name != base.name || domain != base.domain || publicKey != base.publicKey || resolver != base.resolver ||
            transport != base.transport || useNetworkDns != base.useNetworkDns
    androidx.compose.runtime.SideEffect { onDirty(dirty) }
    val snackbar = remember { SnackbarHostState() }
    val saveError = stringResource(R.string.error_save)
    val deleteError = stringResource(R.string.error_delete)
    val scope = rememberCoroutineScope()

    val nameText = name.trim()
    val domainText = ProfileValidation.normalizeDomain(domain)
    val keyText = ProfileValidation.normalizePublicKey(publicKey)
    val resolverText = resolver.trim()
    val networkDns = useNetworkDns && transport == Transport.Udp

    val nameProblem = if (nameText.isEmpty()) stringResource(R.string.error_name_missing) else null
    val domainProblem = when {
        domainText.isEmpty() -> stringResource(R.string.error_domain_missing)
        !ProfileValidation.isDomainValid(domainText) -> stringResource(R.string.error_domain_invalid)
        domainText.length > ProfileValidation.MAX_DOMAIN_LENGTH -> stringResource(R.string.error_domain_too_long)
        else -> null
    }
    val keyProblem = when {
        keyText.isEmpty() -> stringResource(R.string.error_key_missing)
        !ProfileValidation.isPublicKeyValid(keyText) -> stringResource(R.string.error_key_invalid)
        else -> null
    }
    val resolverProblem = when {
        networkDns -> null
        resolverText.isEmpty() -> stringResource(R.string.error_resolver_missing)
        !ProfileValidation.isResolverValid(transport, resolverText) -> stringResource(R.string.error_resolver_invalid)
        else -> null
    }
    val valid = listOf(nameProblem, domainProblem, keyProblem, resolverProblem).all { it == null }

    fun selectTransport(option: Transport) {
        if (resolver.isBlank() || resolver == transport.defaultResolver) {
            resolver = option.defaultResolver
        }
        transport = option
    }

    val fields = remember { List(4) { FocusRequester() } }
    fun save() {
        // Tapping Save is the user's chance to see every problem, even when the form is empty.
        submitted = true
        if (busy) return
        if (!valid) {
            fields[
                listOf(nameProblem, domainProblem, keyProblem, resolverProblem).indexOfFirst {
                    it != null
                }
            ].requestFocus()
            return
        }
        scope.launch {
            busy = true
            val saved = onSave(
                base.copy(
                    name = nameText,
                    domain = domainText,
                    publicKey = keyText,
                    transport = transport,
                    resolver = resolverText,
                    useNetworkDns = networkDns
                )
            )
            busy = false
            if (!saved) {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(saveError)
            }
        }
    }

    Scaffold(
        modifier = Modifier.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.S &&
                it.nativeKeyEvent.repeatCount == 0
            ) {
                save()
                true
            } else {
                false
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (creating) R.string.add_server else R.string.edit_server)) },
                navigationIcon = {
                    onBack?.let { TooltipIconButton(R.drawable.ic_arrow_back, stringResource(R.string.back), it) }
                },
                actions = {
                    TextButton(onClick = ::save, enabled = !busy) { Text(stringResource(R.string.save)) }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(
                padding
            ).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState())
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FormField(
                    value = name,
                    onValueChange = { name = it },
                    label = R.string.field_name,
                    placeholder = stringResource(R.string.hint_name),
                    error = nameProblem.takeIf { submitted || name != base.name },
                    keyboard = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.focusRequester(fields[0])
                )
                FormField(
                    value = domain,
                    onValueChange = { domain = it },
                    modifier = Modifier.focusRequester(fields[1]),
                    label = R.string.field_domain,
                    placeholder = stringResource(R.string.hint_domain),
                    error = domainProblem.takeIf { submitted || domain != base.domain },
                    keyboard = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    )
                )
                FormField(
                    value = publicKey,
                    onValueChange = { publicKey = it },
                    modifier = Modifier.focusRequester(fields[2]),
                    label = R.string.field_public_key,
                    placeholder = stringResource(R.string.hint_public_key),
                    error = keyProblem.takeIf { submitted || publicKey != base.publicKey },
                    onDone = ::save,
                    keyboard = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = if (networkDns) ImeAction.Done else ImeAction.Next
                    )
                )

                Text(
                    stringResource(R.string.label_transport),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp)
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Transport.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = transport == option,
                            onClick = { selectTransport(option) },
                            shape = SegmentedButtonDefaults.itemShape(index, Transport.entries.size)
                        ) { Text(stringResource(option.label)) }
                    }
                }
                Text(
                    stringResource(transport.help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (transport == Transport.Udp) {
                    SwitchRow(
                        title = stringResource(R.string.use_network_dns),
                        summary = stringResource(R.string.use_network_dns_summary),
                        checked = useNetworkDns,
                        onCheckedChange = { useNetworkDns = it }
                    )
                }

                if (!networkDns) {
                    FormField(
                        value = resolver,
                        onValueChange = { resolver = it },
                        modifier = Modifier.focusRequester(fields[3]),
                        onDone = ::save,
                        label = R.string.label_resolver,
                        placeholder = transport.defaultResolver,
                        error = resolverProblem.takeIf { submitted || resolver != base.resolver },
                        keyboard = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        )
                    )
                }

                if (onDelete != null) {
                    HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 8.dp))
                    OutlinedButton(
                        onClick = { deleting = true },
                        enabled = !busy,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) { Text(stringResource(R.string.delete_server)) }
                }
            }
        }
    }

    if (deleting && onDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.delete_server_title, base.name),
            text = stringResource(R.string.delete_server_body),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                deleting = false
                if (!busy) {
                    scope.launch {
                        busy = true
                        val deleted = onDelete(base)
                        busy = false
                        if (!deleted) {
                            snackbar.currentSnackbarData?.dismiss()
                            snackbar.showSnackbar(deleteError)
                        }
                    }
                }
            },
            onDismiss = { deleting = false }
        )
    }
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
    placeholder: String,
    error: String?,
    keyboard: KeyboardOptions,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {}
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        placeholder = { Text(placeholder) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        singleLine = true,
        modifier = modifier.fillMaxWidth()
    )
}

/** A whole-row switch, as in system settings: the row is the touch target and the switch only shows state. */
@Composable
private fun SwitchRow(title: String, summary: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

private val Transport.help: Int
    get() = when (this) {
        Transport.Udp -> R.string.transport_udp_help
        Transport.Dot -> R.string.transport_dot_help
        Transport.Doh -> R.string.transport_doh_help
    }

private val Transport.label: Int
    get() = when (this) {
        Transport.Udp -> R.string.transport_udp
        Transport.Dot -> R.string.transport_dot
        Transport.Doh -> R.string.transport_doh
    }
