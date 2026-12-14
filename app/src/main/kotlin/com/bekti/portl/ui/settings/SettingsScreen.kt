package com.bekti.portl.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bekti.portl.R
import com.bekti.portl.data.Routing
import com.bekti.portl.ui.components.TooltipIconButton

/** A page in Settings, shown beside the category list on wide windows. */
enum class SettingsCategory(@StringRes val title: Int, @StringRes val summary: Int, @DrawableRes val icon: Int) {
    Server(R.string.server, R.string.server_summary, R.drawable.ic_tunnel),
    Apps(R.string.apps, R.string.routing_all, R.drawable.ic_apps),
    Diagnostics(R.string.diagnostics, R.string.diagnostics_summary, R.drawable.ic_network_check),
    Logs(R.string.logs, R.string.logs_summary, R.drawable.ic_logs),
    About(R.string.about, R.string.about_summary, R.drawable.ic_info)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    selected: SettingsCategory?,
    onSelect: (SettingsCategory) -> Unit,
    onBack: () -> Unit,
    appsSummary: String? = null
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    TooltipIconButton(R.drawable.ic_arrow_back, stringResource(R.string.back), onBack)
                }
            )
        }
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            items(SettingsCategory.entries) { category ->
                ListItem(
                    selected = category == selected,
                    onClick = { onSelect(category) },
                    supportingContent = {
                        Text(
                            if (category == SettingsCategory.Apps &&
                                appsSummary != null
                            ) {
                                appsSummary
                            } else {
                                stringResource(category.summary)
                            }
                        )
                    },
                    leadingContent = { Icon(painterResource(category.icon), contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(stringResource(category.title))
                }
            }
        }
    }
}

/** Fills the detail pane until a category is chosen. */
@Composable
fun SettingsPlaceholder() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.settings_placeholder), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun routingSummary(routing: Routing): String = when (routing.mode) {
    Routing.Mode.All -> stringResource(R.string.routing_all)
    Routing.Mode.Only -> stringResource(R.string.only_count, routing.packages.size)
    Routing.Mode.Except -> stringResource(R.string.except_count, routing.packages.size)
}
