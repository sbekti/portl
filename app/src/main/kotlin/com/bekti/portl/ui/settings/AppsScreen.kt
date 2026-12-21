package com.bekti.portl.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.bekti.portl.R
import com.bekti.portl.data.InstalledApp
import com.bekti.portl.data.Routing
import com.bekti.portl.data.loadLaunchableApps
import com.bekti.portl.ui.components.BackTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Home > Apps: the three routing modes and the app picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(routing: Routing, onRouting: suspend ((Routing) -> Routing) -> Boolean, onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val saveError = stringResource(R.string.error_routing_save)
    fun update(change: (Routing) -> Routing) {
        scope.launch {
            if (!onRouting(change)) {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(saveError)
            }
        }
    }
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var unlisted by remember { mutableStateOf(emptySet<String>()) }
    var loadFailed by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val iconPixels = with(LocalDensity.current) { ICON_SIZE.roundToPx() }
    var focusSearch by remember { mutableStateOf(false) }
    LaunchedEffect(routing.mode) { if (routing.mode == Routing.Mode.All) focusSearch = false }
    var search by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            try {
                Result.success(loadLaunchableApps(context))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
        // Opening the page never changes the saved selection. A selected app missing from the list may be
        // hidden or uninstalled, so it stays selected, shown by package name, until it is unchecked here.
        // Selected apps come first, in the order they had when the page opened, so rows do not jump on tap.
        loaded.onSuccess { list ->
            unlisted = routing.packages - list.mapTo(HashSet()) { it.packageName }
            apps = (unlisted.sorted().map { InstalledApp(it, it) } + list)
                .sortedByDescending { it.packageName in routing.packages }
        }.onFailure { loadFailed = true }
    }

    Scaffold(
        modifier = Modifier.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.F &&
                it.nativeKeyEvent.repeatCount == 0 &&
                routing.mode != Routing.Mode.All
            ) {
                focusSearch = true
                scope.launch { listState.scrollToItem(Routing.Mode.entries.size + 3) }
                true
            } else {
                false
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar(stringResource(R.string.apps), onBack)
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            contentPadding = padding,
            modifier = Modifier.consumeWindowInsets(padding).imePadding()
        ) {
            item(contentType = "text") {
                Text(
                    stringResource(R.string.apps_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }

            items(Routing.Mode.entries, key = { it.name }, contentType = { "mode" }) { mode ->
                val selected = routing.mode == mode
                ListItem(
                    leadingContent = { RadioButton(selected = selected, onClick = null) },
                    modifier = Modifier.selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { update { it.copy(mode = mode) } }
                    )
                ) {
                    Text(stringResource(mode.label))
                }
            }

            item(contentType = "text") {
                HelpText(stringResource(routing.mode.hint))
                if (routing.mode == Routing.Mode.Only && routing.packages.isEmpty()) {
                    Text(
                        stringResource(R.string.error_only_no_apps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            if (routing.mode != Routing.Mode.All) {
                item(contentType = "title") {
                    SectionTitle(stringResource(R.string.selected_apps, routing.packages.size))
                }
                item(contentType = "search") {
                    val searchFocus = remember { FocusRequester() }
                    LaunchedEffect(focusSearch) {
                        if (focusSearch) {
                            searchFocus.requestFocus()
                            focusSearch = false
                        }
                    }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text(stringResource(R.string.search_apps)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Search
                        ),
                        modifier = Modifier.focusRequester(
                            searchFocus
                        ).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                val available = apps
                val filtered = available?.filter {
                    it.label.contains(search, ignoreCase = true) ||
                        it.packageName.contains(search, ignoreCase = true)
                }
                when {
                    available == null -> item(contentType = "text") {
                        HelpText(stringResource(if (loadFailed) R.string.apps_load_failed else R.string.apps_loading))
                    }

                    filtered.isNullOrEmpty() -> item(contentType = "text") {
                        HelpText(
                            stringResource(if (available.isEmpty()) R.string.apps_empty else R.string.apps_no_match)
                        )
                    }

                    else -> items(filtered, key = { it.packageName }, contentType = { "app" }) { app ->
                        AppRow(
                            app = app,
                            iconPixels = iconPixels,
                            listed = app.packageName !in unlisted,
                            checked = app.packageName in routing.packages,
                            onToggle = {
                                update { current ->
                                    current.copy(
                                        packages = if (app.packageName in current.packages) {
                                            current.packages - app.packageName
                                        } else {
                                            current.packages + app.packageName
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            }

            item(contentType = "text") {
                if (routing.mode != Routing.Mode.All) HelpText(stringResource(R.string.apps_note))
                HelpText(stringResource(R.string.pending_changes))
            }
        }
    }
}

@Composable
private fun AppRow(app: InstalledApp, iconPixels: Int, listed: Boolean, checked: Boolean, onToggle: () -> Unit) {
    ListItem(
        leadingContent = { AppIcon(app.packageName, iconPixels) },
        supportingContent = {
            Text(
                if (listed) app.packageName else stringResource(R.string.app_not_listed),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
    ) {
        Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AppIcon(packageName: String, pixels: Int) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, packageName, pixels) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName)
                    .toBitmap(pixels, pixels)
                    .asImageBitmap()
            }.getOrNull()
        }
    }
    val bitmap = image
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(ICON_SIZE))
    } else {
        Spacer(Modifier.size(ICON_SIZE))
    }
}

private val ICON_SIZE = 40.dp

private val Routing.Mode.label: Int
    get() = when (this) {
        Routing.Mode.All -> R.string.routing_all
        Routing.Mode.Only -> R.string.routing_only
        Routing.Mode.Except -> R.string.routing_except
    }

private val Routing.Mode.hint: Int
    get() = when (this) {
        Routing.Mode.All -> R.string.routing_all_hint
        Routing.Mode.Only -> R.string.routing_only_hint
        Routing.Mode.Except -> R.string.routing_except_hint
    }
