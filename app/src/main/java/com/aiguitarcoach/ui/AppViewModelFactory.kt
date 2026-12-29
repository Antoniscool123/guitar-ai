package com.aiguitarcoach.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel

/** Lille factory-helper så skærme kan bygge ViewModels med AppContainer uden Hilt/KSP. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String,
    crossinline factory: () -> VM
): VM = viewModel(
    key = key,
    factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
            factory() as T
    }
)
