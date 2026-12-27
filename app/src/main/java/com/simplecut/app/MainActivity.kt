package com.simplecut.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.simplecut.app.ui.EditorScreen
import com.simplecut.app.ui.HomeScreen

private val Colors = darkColorScheme(
    primary = Color(0xFF8B6CFF), onPrimary = Color.White,
    background = Color(0xFF0E0E12), surface = Color(0xFF0E0E12),
    surfaceVariant = Color(0xFF1B1B22), secondaryContainer = Color(0xFF2C2547),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = Colors) {
                Surface(Modifier.fillMaxSize()) {
                    var openId by rememberSaveable { mutableStateOf<String?>(null) }
                    val id = openId
                    Surface(Modifier.safeDrawingPadding()) {
                        if (id == null) HomeScreen(onOpen = { openId = it })
                        else EditorScreen(id, onBack = { openId = null })
                    }
                }
            }
        }
    }
}
