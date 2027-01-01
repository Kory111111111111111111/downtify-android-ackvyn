package com.henriquesebastiao.downtify.feature.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.podcasts.PodcastsRepository
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.network.dto.PodcastSearchResultDto
import com.henriquesebastiao.downtify.ui.common.LoadError
import com.henriquesebastiao.downtify.ui.common.loadError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PodcastsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val shows: List<PodcastShow> = emptyList(),
    val error: LoadError? = null,
    val hasWebSession: Boolean = false,
    val username: String = "",
    val signingIn: Boolean = false,
    val loginError: Boolean = false,
    val searching: Boolean = false,
    val searchDone: Boolean = false,
    val searchResults: List<PodcastSearchResultDto> = emptyList(),
    val busyUrl: String? = null,
)

sealed interface PodcastsMessage {
    data class Subscribed(val name: String) : PodcastsMessage
    data object Unsubscribed : PodcastsMessage
    data object NeedsLogin : PodcastsMessage
    data object Failed : PodcastsMessage
}

/** The shows the server is subscribed to, plus in-app search/subscribe/unsubscribe via the web session cookie. */
@HiltViewModel
class PodcastsViewModel @Inject constructor(
    private val podcasts: PodcastsRepository,
    private val server: ServerRepository,
) : ViewModel() {
    private val state = MutableStateFlow(
        PodcastsUiState(
            hasWebSession = server.webSessionCookie.value != null,
            username = server.session.value?.username.orEmpty(),
        ),
    )
    val uiState: StateFlow<PodcastsUiState> = state.asStateFlow()

    private val messageChannel = Channel<PodcastsMessage>(Channel.BUFFERED)
    val messages: Flow<PodcastsMessage> = messageChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            server.webSessionCookie.collect { cookie ->
                state.update { it.copy(hasWebSession = cookie != null) }
            }
        }
        load(initial = true)
    }

    fun refresh() = load(initial = false)

    fun signInWebSession(username: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            state.update { it.copy(signingIn = true, loginError = false) }
            val ok = server.signInWebSession(username, password)
            state.update { it.copy(signingIn = false, loginError = !ok, hasWebSession = ok || it.hasWebSession) }
            if (ok) onSuccess()
        }
    }

    fun clearLoginError() {
        state.update { it.copy(loginError = false) }
    }

    fun clearSearch() {
        state.update { it.copy(searching = false, searchDone = false, searchResults = emptyList()) }
    }

    fun searchPodcasts(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        if (q.startsWith("http://") || q.startsWith("https://")) {
            subscribe(q, name = null)
            return
        }
        viewModelScope.launch {
            state.update { it.copy(searching = true, searchDone = false) }
            when (val result = podcasts.search(q)) {
                is ServerResult.Ok -> state.update {
                    it.copy(searching = false, searchDone = true, searchResults = result.value)
                }

                is ServerResult.Failed -> {
                    state.update { it.copy(searching = false, searchDone = true) }
                    if (result.status == 401 || result.status == 403) {
                        messageChannel.send(PodcastsMessage.NeedsLogin)
                    } else {
                        messageChannel.send(PodcastsMessage.Failed)
                    }
                }

                ServerResult.Unreachable -> {
                    state.update { it.copy(searching = false, searchDone = true) }
                    messageChannel.send(PodcastsMessage.Failed)
                }
            }
        }
    }

    fun subscribe(url: String, name: String?) {
        viewModelScope.launch {
            state.update { it.copy(busyUrl = url) }
            when (val result = podcasts.subscribe(url, name)) {
                is ServerResult.Ok -> {
                    messageChannel.send(PodcastsMessage.Subscribed(result.value.name.ifBlank { name ?: url }))
                    load(initial = false)
                }

                is ServerResult.Failed -> {
                    if (result.status == 401 || result.status == 403) {
                        messageChannel.send(PodcastsMessage.NeedsLogin)
                    } else {
                        messageChannel.send(PodcastsMessage.Failed)
                    }
                }

                ServerResult.Unreachable -> messageChannel.send(PodcastsMessage.Failed)
            }
            state.update { it.copy(busyUrl = null) }
        }
    }

    fun unsubscribe(show: PodcastShow) {
        viewModelScope.launch {
            when (val result = podcasts.unsubscribe(show.id)) {
                is ServerResult.Ok -> {
                    state.update { it.copy(shows = it.shows.filterNot { s -> s.id == show.id }) }
                    messageChannel.send(PodcastsMessage.Unsubscribed)
                }

                is ServerResult.Failed -> {
                    if (result.status == 401 || result.status == 403) {
                        messageChannel.send(PodcastsMessage.NeedsLogin)
                    } else {
                        messageChannel.send(PodcastsMessage.Failed)
                    }
                }

                ServerResult.Unreachable -> messageChannel.send(PodcastsMessage.Failed)
            }
        }
    }

    private fun load(initial: Boolean) {
        state.update { if (initial) it.copy(loading = true) else it.copy(refreshing = true) }
        viewModelScope.launch {
            val result = podcasts.shows()
            state.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    // Keep what was on screen when a refresh fails.
                    shows = (result as? ServerResult.Ok)?.value ?: it.shows,
                    error = result.loadError(),
                )
            }
        }
    }
}
