package com.henriquesebastiao.downtify.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.SyncStatus
import com.henriquesebastiao.downtify.core.data.session.ConnectionState
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.data.sync.SyncCoordinator
import com.henriquesebastiao.downtify.feature.home.ServerStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class DrawerStatusState(
    val serverName: String = "",
    val status: ServerStatus = ServerStatus.Streaming,
    val syncing: Boolean = false,
)

@HiltViewModel
class DrawerViewModel @Inject constructor(
    server: ServerRepository,
    library: LibraryRepository,
    private val sync: SyncCoordinator,
) : ViewModel() {
    val statusState: StateFlow<DrawerStatusState> = combine(
        server.session,
        server.connection,
        library.syncStatus,
    ) { session, connection, syncStatus ->
        val name = session?.serverName.orEmpty().ifBlank { session?.baseUrl.orEmpty().substringAfter("://") }
        val status = when {
            connection == ConnectionState.DifferentServer -> ServerStatus.DifferentServer
            syncStatus is SyncStatus.Syncing -> ServerStatus.Syncing
            syncStatus is SyncStatus.Failed && syncStatus.offline -> ServerStatus.Unreachable
            connection == ConnectionState.Unreachable -> ServerStatus.Unreachable
            else -> ServerStatus.Streaming
        }
        DrawerStatusState(
            serverName = name,
            status = status,
            syncing = syncStatus is SyncStatus.Syncing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DrawerStatusState())

    // Stats is always reachable in the sidebar: uses CLIENT capability when supported, or prompts inline web login.
    val statsEnabled: StateFlow<Boolean> = combine(
        server.serverInfo,
        server.webSessionCookie,
    ) { info, cookie ->
        info?.capabilities?.stats == true || cookie != null || true
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), true)

    fun refreshSync() = sync.requestSync(refresh = true)
}
