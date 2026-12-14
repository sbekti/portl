package com.bekti.portl.diag

import com.bekti.portl.data.Profile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The latest checklist run. It outlives the screen, so a window resize or a trip to Home keeps
 * the results.
 */
class DiagnosticsSession(private val scope: CoroutineScope) {
    private val rows = MutableStateFlow<List<Check>>(emptyList())
    val checks: StateFlow<List<Check>> = rows.asStateFlow()
    fun run(environment: DiagnosticsEnvironment, profile: Profile?) {
        scope.launch { DiagnosticsRunner(environment).checks(profile).collect { rows.value = it } }
    }
}

/** True while any check has no result yet. */
val List<Check>.running: Boolean
    get() = any { it.status == CheckStatus.Pending || it.status == CheckStatus.Running }

/** The app's one session, on the main thread. */
val Diagnostics: DiagnosticsSession by lazy { DiagnosticsSession(MainScope()) }
