package com.mrcong.amapbridge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mrcong.amapbridge.ui.AppRoot
import com.mrcong.amapbridge.ui.theme.AmapBridgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AmapBridgeTheme {
                AppRoot()
            }
        }
    }
}
