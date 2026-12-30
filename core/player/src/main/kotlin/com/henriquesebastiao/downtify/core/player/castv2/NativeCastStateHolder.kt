package com.henriquesebastiao.downtify.core.player.castv2

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NativeCastUiState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val device: CastV2Device? = null,
    val volume: Float = 0.5f,
    val muted: Boolean = false,
    val error: String? = null,
)

/** Shared singleton state between [PlaybackService] and [PlayerController] for Native CastV2. */
@Singleton
class NativeCastStateHolder @Inject constructor() {
    private val mutable = MutableStateFlow(NativeCastUiState())
    val state: StateFlow<NativeCastUiState> = mutable.asStateFlow()

    internal fun update(state: NativeCastUiState) {
        mutable.value = state
    }
}
