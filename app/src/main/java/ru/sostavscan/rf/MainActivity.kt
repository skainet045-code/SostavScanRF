package ru.sostavscan.rf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ru.sostavscan.rf.ui.SostavScanApp
import ru.sostavscan.rf.ui.theme.SostavScanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SostavScanTheme {
                SostavScanApp()
            }
        }
    }
}
