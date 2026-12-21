package com.bekti.portl.data

import android.content.Context
import android.content.Intent

data class InstalledApp(val packageName: String, val label: String)

/** Launchable apps the user can put in the tunnel. Portl hides itself. */
fun loadLaunchableApps(context: Context): List<InstalledApp> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val manager = context.packageManager
    return manager.queryIntentActivities(intent, 0).asSequence()
        .mapNotNull { it.activityInfo?.applicationInfo }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .map { InstalledApp(it.packageName, it.loadLabel(manager).toString()) }
        .sortedBy { it.label.lowercase() }
        .toList()
}
