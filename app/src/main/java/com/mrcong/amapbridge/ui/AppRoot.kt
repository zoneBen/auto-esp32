package com.mrcong.amapbridge.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.mrcong.amapbridge.ui.home.HomeScreen
import com.mrcong.amapbridge.ui.logs.LogScreen
import com.mrcong.amapbridge.ui.settings.SettingsScreen

private enum class Tab(val label: String, val glyph: String) {
    HOME("桥接", "◎"),
    LOGS("日志", "≡"),
    SETTINGS("设置", "⚙"),
}

@Composable
fun AppRoot() {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Text(t.glyph, fontSize = 18.sp) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.HOME -> HomeScreen(
                    onOpenLogs = { tab = Tab.LOGS },
                    onOpenSettings = { tab = Tab.SETTINGS },
                )
                Tab.LOGS -> LogScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}
