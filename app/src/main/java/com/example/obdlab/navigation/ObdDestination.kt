package com.example.obdlab.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface ObdDestination : NavKey {
    @Serializable data object Home : ObdDestination
    @Serializable data object Connection : ObdDestination
    @Serializable data object Console : ObdDestination
    @Serializable data object Accelerator : ObdDestination
    @Serializable data object Recordings : ObdDestination
    @Serializable data object FaultCodes : ObdDestination
    @Serializable data object Discovery : ObdDestination
}
