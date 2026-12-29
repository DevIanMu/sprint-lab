package com.sprint

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.sprint.ui.SprintNavHost
import com.sprint.ui.theme.SprintColors
import com.sprint.ui.theme.SprintTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SprintTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = SprintColors.Canvas) {
                    SprintNavHost()
                }
            }
        }
    }
}
