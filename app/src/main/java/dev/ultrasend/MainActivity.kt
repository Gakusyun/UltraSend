package dev.ultrasend

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.ultrasend.ui.UltraSendRoot
import dev.ultrasend.ui.theme.UltraSendTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UltraSendTheme {
                UltraSendRoot()
            }
        }
    }
}
