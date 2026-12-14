package com.bekti.portl

import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.bekti.portl.ui.PortlApp
import com.bekti.portl.ui.theme.PortlTheme

class MainActivity : ComponentActivity() {
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        data.add(
            KeyboardShortcutGroup(
                getString(R.string.app_name),
                listOf(
                    KeyboardShortcutInfo(
                        getString(R.string.save),
                        KeyEvent.KEYCODE_S,
                        KeyEvent.META_CTRL_ON
                    ),
                    KeyboardShortcutInfo(
                        getString(R.string.search_apps),
                        KeyEvent.KEYCODE_F,
                        KeyEvent.META_CTRL_ON
                    )
                )
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PortlTheme {
                PortlApp()
            }
        }
    }
}
