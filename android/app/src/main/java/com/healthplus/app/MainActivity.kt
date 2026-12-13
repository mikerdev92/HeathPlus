package com.healthplus.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.healthplus.app.ui.navigation.HealthPlusNavHost
import com.healthplus.app.ui.theme.HealthPlusTheme
import dagger.hilt.android.AndroidEntryPoint

// AppCompatActivity (not ComponentActivity) so AppCompatDelegate.setApplicationLocales recreates it on language change.
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HealthPlusTheme {
                HealthPlusNavHost()
            }
        }
    }
}
