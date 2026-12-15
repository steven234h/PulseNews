package com.pulse.news

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.pulse.news.ui.PulseAppRoot
import com.pulse.news.ui.theme.PulseNewsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PulseNewsApplication).container
        setContent {
            PulseNewsTheme {
                PulseAppRoot(container = container)
            }
        }
    }
}
