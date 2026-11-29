package com.universalconverter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.universalconverter.app.core.ui.ConverterTheme
import com.universalconverter.app.hub.ConverterHubScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ConverterTheme {
                ConverterHubScreen()
            }
        }
    }
}
