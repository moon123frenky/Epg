package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.EpgCloudApp
import com.example.ui.EpgViewModel
import com.example.ui.theme.EpgCloudTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val container = (application as EpgCloudApplication).container
        setContent {
            EpgCloudTheme(darkTheme = true) {
                val vm: EpgViewModel = viewModel(
                    factory = EpgViewModel.Factory(
                        repository = container.repository,
                        localServer = container.localServer,
                    )
                )
                EpgCloudApp(viewModel = vm)
            }
        }
    }
}
