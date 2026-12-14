package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.praat.ui.PraatStudioApp
import com.example.praat.viewmodel.StudioViewModel
import com.example.ui.theme.PraatStudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val studioViewModel: StudioViewModel = viewModel()
            val state by studioViewModel.uiState.collectAsStateWithLifecycle()
            PraatStudioTheme(darkTheme = state.isDarkTheme) {
                PraatStudioApp(viewModel = studioViewModel)
            }
        }
    }
}
