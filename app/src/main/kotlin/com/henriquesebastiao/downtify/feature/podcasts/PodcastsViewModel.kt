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
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Browseable discovery categories for podcasts (Top Charts + genre searches). */
enum class PodcastBrowseCategory(val query: String?) {
    TopCharts(null),
    Music("music"),
    Tech("technology"),
    Comedy("comedy"),
    News("news"),
    TrueCrime("true crime"),
    Science("science"),
}

data class PodcastsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val shows: List<PodcastShow> = emptyList(),
    val error: LoadError? = null,
    val hasWebSession: Boolean = false,
    val username: String = "",
    val signingIn: Boolean = false,
    val loginError: Boolean = false,
    val selectedCategory: PodcastBrowseCategory? = PodcastBrowseCategory.TopCharts,
    val browseQuery: String = "",
    val browseLoading: Boolean = false,
    val browseDone: Boolean = false,
    val browseResults: List<PodcastSearchResultDto> = emptyList(),
    val busyKey: String? = null,
)

sealed interface PodcastsMessage {
    data class Subscribed(val name: String) : PodcastsMessage
    data object AlreadySubscribed : PodcastsMessage
    data object Unsubscribed : PodcastsMessage
    data object NeedsLogin : PodcastsMessage
    data object Failed : PodcastsMessage
}

private sealed interface PendingSubscribe {
    data class Item(val item: PodcastSearchResultDto) : PendingSubscribe
    data class Url(val url: String) : PendingSubscribe
}

/** The shows the server is subscribed to, plus browseable discovery and in-app subscribe/unsubscribe. */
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

    private var browseJob: Job? = null
    private var pendingSubscribe: PendingSubscribe? = null

    init {
        viewModelScope.launch {
            server.webSessionCookie.collect { cookie ->
                state.update { it.copy(hasWebSession = cookie != null) }
            }
        }
        load(initial = true)
        loadCategory(PodcastBrowseCategory.TopCharts)
    }

    fun refresh() {
        load(initial = false)
        if (state.value.shows.isEmpty()) {
            val cat = state.value.selectedCategory
            if (cat != null) loadCategory(cat, forceRefresh = true)
        }
    }

    fun signInWebSession(username: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            state.update { it.copy(signingIn = true, loginError = false) }
            val ok = server.signInWebSession(username, password)
            state.update { it.copy(signingIn = false, loginError = !ok, hasWebSession = ok || it.hasWebSession) }
            if (ok) {
                onSuccess()
                val pending = pendingSubscribe
                pendingSubscribe = null
                when (pending) {
                    is PendingSubscribe.Item -> subscribeItem(pending.item)
                    is PendingSubscribe.Url -> subscribeUrl(pending.url)
                    null -> Unit
                }
            }
        }
    }

    fun clearLoginError() {
        state.update { it.copy(loginError = false) }
    }

    fun dismissPendingSubscribe() {
        pendingSubscribe = null
    }

    fun selectCategory(category: PodcastBrowseCategory) {
        loadCategory(category)
    }

    fun ensureBrowseLoaded() {
        val current = state.value
        if (!current.browseLoading && current.browseResults.isEmpty()) {
            loadCategory(current.selectedCategory ?: PodcastBrowseCategory.TopCharts)
        }
    }

    fun searchPodcasts(query: String) {
        val q = query.trim()
        if (q.isBlank()) {
            loadCategory(PodcastBrowseCategory.TopCharts)
            return
        }
        if (q.startsWith("http://") || q.startsWith("https://")) {
            subscribeUrl(q)
            return
        }
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            state.update {
                it.copy(
                    selectedCategory = null,
                    browseQuery = q,
                    browseLoading = true,
                    browseDone = false,
                )
            }
            val results = podcasts.search(q)
            state.update {
                it.copy(
                    browseLoading = false,
                    browseDone = true,
                    browseResults = results,
                )
            }
        }
    }

    fun subscribeItem(item: PodcastSearchResultDto) {
        if (!state.value.hasWebSession) {
            pendingSubscribe = PendingSubscribe.Item(item)
            viewModelScope.launch { messageChannel.send(PodcastsMessage.NeedsLogin) }
            return
        }
        val key = item.stableKey
        viewModelScope.launch {
            state.update { it.copy(busyKey = key) }
            when (val result = podcasts.subscribeItem(item)) {
                is ServerResult.Ok -> {
                    messageChannel.send(PodcastsMessage.Subscribed(result.value.name.ifBlank { item.displayTitle }))
                    load(initial = false)
                }

                is ServerResult.Failed -> {
                    when (result.status) {
                        401, 403 -> {
                            pendingSubscribe = PendingSubscribe.Item(item)
                            messageChannel.send(PodcastsMessage.NeedsLogin)
                        }

                        409 -> {
                            messageChannel.send(PodcastsMessage.AlreadySubscribed)
                            load(initial = false)
                        }

                        else -> messageChannel.send(PodcastsMessage.Failed)
                    }
                }

                ServerResult.Unreachable -> messageChannel.send(PodcastsMessage.Failed)
            }
            state.update { it.copy(busyKey = null) }
        }
    }

    fun subscribeUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        if (!state.value.hasWebSession) {
            pendingSubscribe = PendingSubscribe.Url(clean)
            viewModelScope.launch { messageChannel.send(PodcastsMessage.NeedsLogin) }
            return
        }
        viewModelScope.launch {
            state.update { it.copy(busyKey = clean) }
            when (val result = podcasts.subscribeUrl(clean)) {
                is ServerResult.Ok -> {
                    messageChannel.send(PodcastsMessage.Subscribed(result.value.name.ifBlank { clean }))
                    load(initial = false)
                }

                is ServerResult.Failed -> {
                    when (result.status) {
                        401, 403 -> {
                            pendingSubscribe = PendingSubscribe.Url(clean)
                            messageChannel.send(PodcastsMessage.NeedsLogin)
                        }

                        409 -> {
                            messageChannel.send(PodcastsMessage.AlreadySubscribed)
                            load(initial = false)
                        }

                        else -> messageChannel.send(PodcastsMessage.Failed)
                    }
                }

                ServerResult.Unreachable -> messageChannel.send(PodcastsMessage.Failed)
            }
            state.update { it.copy(busyKey = null) }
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

    private fun loadCategory(category: PodcastBrowseCategory, forceRefresh: Boolean = false) {
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            state.update {
                it.copy(
                    selectedCategory = category,
                    browseQuery = "",
                    browseLoading = true,
                    browseDone = false,
                )
            }
            val results = when (val q = category.query) {
                null -> podcasts.topCharts(forceRefresh)
                else -> podcasts.search(q)
            }
            state.update {
                it.copy(
                    browseLoading = false,
                    browseDone = true,
                    browseResults = results,
                )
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
