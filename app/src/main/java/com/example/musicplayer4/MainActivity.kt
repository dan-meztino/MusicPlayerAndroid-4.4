// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       MAIN ACTIVITY
// ════════════════════════════════════════════════════════════════════════════════════════════════
// The only Activity. It asks for the notification permission (needed to show the player in the
// notification shade on Android 13+), shows the screen, and saves state when the app leaves the screen.

package com.example.musicplayer4

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.example.musicplayer4.ui.AppScreen
import com.example.musicplayer4.ui.AppTheme
import com.example.musicplayer4.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* either answer is fine */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { AppTheme { AppScreen(vm) } }
    }

    override fun onStop() {
        vm.persistAll()
        super.onStop()
    }
}
