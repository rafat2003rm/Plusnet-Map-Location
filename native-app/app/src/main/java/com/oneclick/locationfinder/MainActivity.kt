package com.oneclick.locationfinder

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.update.UpdateViewModel
import com.oneclick.locationfinder.ui.AppRoot
import com.oneclick.locationfinder.ui.theme.PlusnetTheme

/**
 * Single-activity native Compose app. Edge-to-edge with proper status-bar
 * and navigation-bar insets handled by the Material scaffold.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val updateViewModel: UpdateViewModel = viewModel()
            val themeMode by viewModel.themeMode.collectAsState()
            PlusnetTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot(viewModel = viewModel, updateViewModel = updateViewModel)
                }
            }
        }
    }
}
