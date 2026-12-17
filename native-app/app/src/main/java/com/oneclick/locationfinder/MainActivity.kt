package com.oneclick.locationfinder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.update.UpdateNotificationManager
import com.oneclick.locationfinder.core.update.UpdateNotificationPolicy
import com.oneclick.locationfinder.core.update.UpdateViewModel
import com.oneclick.locationfinder.ui.AppRoot
import com.oneclick.locationfinder.ui.theme.PlusnetTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single-activity native Compose app. Edge-to-edge with proper status-bar
 * and navigation-bar insets handled by the material scaffold.
 */
class MainActivity : ComponentActivity() {
    private val updateViewModel: UpdateViewModel by viewModels()
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionOnce()
        handleUpdateIntent(intent)
        setContent {
            val viewModel: MainViewModel = viewModel()
            val themeMode by viewModel.themeMode.collectAsState()
            PlusnetTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot(viewModel = viewModel, updateViewModel = updateViewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    private fun requestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        lifecycleScope.launch {
            val shouldRequest = withContext(Dispatchers.IO) {
                val prefs = getSharedPreferences(
                    UpdateNotificationPolicy.PREFS_NAME,
                    MODE_PRIVATE,
                )
                val requested = prefs.getBoolean(
                    UpdateNotificationPolicy.KEY_NOTIFICATION_PERMISSION_REQUESTED,
                    false,
                )
                val granted = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
                if (!requested && !granted) true else false
            }
            if (shouldRequest) {
                val launched = runCatching {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }.isSuccess
                if (launched) {
                    withContext(Dispatchers.IO) {
                        getSharedPreferences(
                            UpdateNotificationPolicy.PREFS_NAME,
                            MODE_PRIVATE,
                        ).edit()
                            .putBoolean(
                                UpdateNotificationPolicy.KEY_NOTIFICATION_PERMISSION_REQUESTED,
                                true,
                            )
                            .apply()
                    }
                }
            }
        }
    }

    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE, false) == true) {
            intent.removeExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE)
            updateViewModel.checkManually()
        }
    }
}
