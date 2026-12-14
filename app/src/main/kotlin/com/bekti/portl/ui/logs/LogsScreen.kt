package com.bekti.portl.ui.logs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bekti.portl.R
import com.bekti.portl.diag.TunnelLog
import com.bekti.portl.diag.logClipboardText
import com.bekti.portl.ui.components.TooltipIconButton
import com.bekti.portl.ui.components.copyText
import com.bekti.portl.ui.components.systemConfirmsCopy
import kotlinx.coroutines.launch

/** The live app and dnstt log. Copy takes the whole buffer; clear affects memory and disk. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(onBack: (() -> Unit)?) {
    val lines by TunnelLog.lines.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val copied = stringResource(R.string.logs_copied)
    val cleared = stringResource(R.string.logs_cleared)

    // Only follow new lines while the user is at the bottom; a scroll up keeps its place.
    val atBottom by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()
            last == null || last.index >= lines.lastIndex - 1
        }
    }
    // Key on the lines, not their size: once the buffer is full, new lines replace old ones.
    LaunchedEffect(lines) {
        if (atBottom && lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    fun copy() {
        scope.launch {
            clipboard.copyText(logClipboardText(lines))
            if (!systemConfirmsCopy) snackbar.showSnackbar(copied)
        }
    }

    fun clear() {
        scope.launch {
            TunnelLog.clear()
            snackbar.showSnackbar(cleared)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.logs)) },
                navigationIcon = {
                    onBack?.let { TooltipIconButton(R.drawable.ic_arrow_back, stringResource(R.string.back), it) }
                },
                actions = {
                    TooltipIconButton(
                        R.drawable.ic_content_copy,
                        stringResource(R.string.copy_logs),
                        ::copy,
                        enabled = lines.isNotEmpty()
                    )
                    TooltipIconButton(
                        R.drawable.ic_delete,
                        stringResource(R.string.clear_logs),
                        ::clear,
                        enabled = lines.isNotEmpty()
                    )
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (lines.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.logs_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp)
                )
            }
        } else {
            SelectionContainer {
                LazyColumn(
                    state = listState,
                    contentPadding = padding,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)
                ) {
                    items(lines) { line ->
                        Text(
                            text = line.toString(),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
