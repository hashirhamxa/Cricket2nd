package livecricket.livecrickettv.cricketstreaming.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import livecricket.livecrickettv.cricketstreaming.database.HighlightEntity
import livecricket.livecrickettv.cricketstreaming.database.LinkEntity
import livecricket.livecrickettv.cricketstreaming.database.StreamingEntity
import livecricket.livecrickettv.cricketstreaming.linksSync.LiveSyncManager
import livecricket.livecrickettv.cricketstreaming.network.AppRepository
import javax.inject.Inject
import kotlin.collections.get

@HiltViewModel
class LinksViewModel @Inject constructor(
    private val repository: AppRepository
) : ViewModel() {

    private val _links = MutableStateFlow<List<LinkEntity>>(emptyList())
    val links: StateFlow<List<LinkEntity>> = _links

    private val _highlights = MutableStateFlow<List<HighlightEntity>>(emptyList())
    val highlights: StateFlow<List<HighlightEntity>> = _highlights

    private val _streaming = MutableStateFlow<StreamingEntity?>(null)
    val streaming: StateFlow<StreamingEntity?> = _streaming

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing

    init {
        loadStreamingData()
    }

    private fun loadStreamingData() {
        viewModelScope.launch {
            repository.getAppFlow().collectLatest { app ->
                if (app != null) {
                    repository.getStreamingDataFlow(app.id).collectLatest { list ->
                        if (list.isNotEmpty()) {
                            _streaming.value = list[0].streaming
                        }
                    }
                }
            }
        }
    }

    /**
     * Manual pull-to-refresh or forced refresh: fetches the latest configuration
     * and atomically updates Room DB, which automatically updates the UI via Flow.
     */
    fun refresh(eventId: Int, isHighlights: Boolean) {
        refreshConfig(force = true)
    }

    fun refreshConfig(force: Boolean = true) {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                repository.fetchAndSaveConfig(force = force) { _, _ -> }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun loadLinks(eventId: Int) {
        viewModelScope.launch {
            repository.getLinksForEventFlow(eventId).collectLatest { linkList ->
                _links.value = linkList
            }
        }
    }

    fun loadHighlights(eventId: Int) {
        viewModelScope.launch {
            repository.getHighlightsForEventFlow(eventId).collectLatest { highlightList ->
                _highlights.value = highlightList
            }
        }
    }
}
