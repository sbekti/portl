package com.bekti.portl.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.bekti.portl.PortlApplication
import com.bekti.portl.R
import com.bekti.portl.data.Routing
import com.bekti.portl.diag.Logger
import com.bekti.portl.diag.using
import com.bekti.portl.ui.components.ConfirmDialog
import com.bekti.portl.ui.home.HomeScreen
import com.bekti.portl.ui.logs.LogsScreen
import com.bekti.portl.ui.profile.ProfileFormScreen
import com.bekti.portl.ui.settings.AboutScreen
import com.bekti.portl.ui.settings.AppsScreen
import com.bekti.portl.ui.settings.DiagnosticsScreen
import com.bekti.portl.ui.settings.SettingsCategory
import com.bekti.portl.ui.settings.SettingsPlaceholder
import com.bekti.portl.ui.settings.SettingsScreen
import com.bekti.portl.ui.settings.routingSummary
import com.bekti.portl.vpn.TunnelState
import com.bekti.portl.vpn.controlledBySystem
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data class SettingsDetailRoute(val category: SettingsCategory) : NavKey

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun PortlApp() {
    val app = LocalContext.current.applicationContext as PortlApplication
    val vault = app.vault
    val tunnels = app.tunnels
    val tunnel by tunnels.state.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(HomeRoute)
    val data by vault.data.collectAsStateWithLifecycle(initialValue = null)
    val windowInfo = currentWindowAdaptiveInfoV2()
    val directive = remember(windowInfo) {
        val default = calculatePaneScaffoldDirective(windowInfo)
        // Auto-focus moves focus into the detail pane when Settings opens, which focuses the server form's
        // first text field and raises the keyboard.
        PaneScaffoldDirective(
            maxHorizontalPartitions = default.maxHorizontalPartitions,
            horizontalPartitionSpacerSize = 0.dp,
            maxVerticalPartitions = default.maxVerticalPartitions,
            verticalPartitionSpacerSize = default.verticalPartitionSpacerSize,
            defaultPanePreferredWidth = default.defaultPanePreferredWidth,
            defaultPanePreferredHeight = default.defaultPanePreferredHeight,
            excludedBounds = default.excludedBounds,
            shouldAutoFocusCurrentDestination = false
        )
    }
    val twoPane = directive.maxHorizontalPartitions > 1
    val listDetail = rememberListDetailSceneStrategy<NavKey>(directive = directive)

    val forms = rememberSaveableStateHolder()
    var dirty by rememberSaveable { mutableStateOf(false) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    var revision by rememberSaveable { mutableIntStateOf(0) }

    fun resetEditor() {
        forms.removeState(revision++)
        dirty = false
    }

    fun leaveSettings() {
        resetEditor()
        while (backStack.size > 1) backStack.removeLastOrNull()
    }

    fun back() {
        if (!twoPane && backStack.lastOrNull() is SettingsDetailRoute) {
            backStack.removeLastOrNull()
        } else if (dirty) {
            discarding = true
        } else {
            leaveSettings()
        }
    }

    if (discarding) {
        ConfirmDialog(
            title = stringResource(R.string.discard_changes),
            text = stringResource(R.string.discard_changes_body),
            confirmLabel = stringResource(R.string.discard),
            onConfirm = {
                discarding = false
                leaveSettings()
            },
            onDismiss = { discarding = false }
        )
    }

    fun openSettings(category: SettingsCategory? = null) {
        backStack.add(SettingsRoute)
        (category ?: SettingsCategory.Server.takeIf { twoPane })?.let { backStack.add(SettingsDetailRoute(it)) }
    }

    fun selectCategory(category: SettingsCategory) {
        val top = backStack.lastOrNull()
        if (top is SettingsDetailRoute) {
            backStack[backStack.lastIndex] = SettingsDetailRoute(category)
        } else {
            backStack.add(SettingsDetailRoute(category))
        }
    }

    NavDisplay(
        backStack = backStack,
        // Screens change at once, without sliding. The predictive back gesture keeps its preview.
        transitionSpec = { INSTANT },
        popTransitionSpec = { INSTANT },
        onBack = ::back,
        sceneStrategies = listOf(listDetail),
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator()
        ),
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(
                    data = data,
                    unreadable = vault.unreadable.collectAsStateWithLifecycle().value,
                    tunnel = tunnel,
                    controller = tunnels,
                    onServer = { openSettings(SettingsCategory.Server) },
                    onSettings = { openSettings() },
                    onLogs = { openSettings(SettingsCategory.Logs) }
                )
            }
            entry<SettingsRoute>(
                metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = { SettingsPlaceholder() })
            ) {
                SettingsScreen(
                    selected = (backStack.lastOrNull() as? SettingsDetailRoute)?.category?.takeIf { twoPane },
                    onSelect = ::selectCategory,
                    appsSummary = routingSummary(data?.routing ?: Routing()),
                    onBack = ::back
                )
            }
            entry<SettingsDetailRoute>(metadata = ListDetailSceneStrategy.detailPane()) { route ->
                // Detail pages show a back arrow only when they fill the window.
                val onBack = if (twoPane) null else ::back
                when (route.category) {
                    SettingsCategory.Server -> {
                        val current = data ?: return@entry
                        val profile = current.server
                        fun complete() {
                            resetEditor()
                            if (!twoPane) back()
                        }
                        forms.SaveableStateProvider(revision) {
                            ProfileFormScreen(
                                initial = profile,
                                onSave = { saved ->
                                    val ok = runCatching { vault.saveProfile(saved) }
                                        .onFailure { log.warn("saving the server failed", it) }.isSuccess
                                    if (ok) complete()
                                    ok
                                },
                                onDelete = if (profile == null || tunnel.controlledBySystem) {
                                    null
                                } else {
                                    {
                                        val ok = runCatching { tunnels.deleteProfile(vault, profile.id) }
                                            .onFailure { log.warn("deleting the server failed", it) }.isSuccess
                                        if (ok) complete()
                                        ok
                                    }
                                },
                                onBack = onBack,
                                onDirty = { dirty = it }
                            )
                        }
                    }

                    SettingsCategory.Logs -> LogsScreen(onBack)

                    SettingsCategory.Apps -> AppsScreen(
                        routing = data?.routing ?: Routing(),
                        onRouting = { change ->
                            runCatching { vault.updateRouting(change) }
                                .onFailure { log.warn("saving app routing failed", it) }.isSuccess
                        },
                        onBack = onBack
                    )

                    SettingsCategory.Diagnostics -> DiagnosticsScreen(
                        profile = data?.server,
                        connected = tunnel is TunnelState.Connected,
                        onUse = { route ->
                            val profile = data?.server
                            profile != null && runCatching { vault.saveProfile(profile.using(route)) }
                                .onFailure { log.warn("saving the route failed", it) }.isSuccess
                        },
                        onReconnect = {
                            data?.let { current ->
                                current.server?.let { tunnels.connect(it, current.routing, reconnect = true) }
                            }
                        },
                        onBack = onBack
                    )

                    SettingsCategory.About -> AboutScreen(onBack)
                }
            }
        }
    )
}

private val log = Logger("data")

private val INSTANT = EnterTransition.None togetherWith ExitTransition.None
