package com.gemmatoolkit.core.input

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Emits events when the user presses Volume Down while a tool requests hardware shutter capture.
 */
class HardwareKeyBus {
    @Volatile
    var interceptVolumeDown: Boolean = false

    private val _volumeDown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val volumeDown: SharedFlow<Unit> = _volumeDown

    fun onVolumeDown(): Boolean {
        if (!interceptVolumeDown) return false
        _volumeDown.tryEmit(Unit)
        return true
    }
}

val LocalHardwareKeyBus = staticCompositionLocalOf { HardwareKeyBus() }
