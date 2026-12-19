package livecricket.livecrickettv.cricketstreaming.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import livecricket.livecrickettv.cricketstreaming.database.MatchEntity
import livecricket.livecrickettv.cricketstreaming.network.AppRepository
import livecricket.livecrickettv.cricketstreaming.network.MatchRepository
import javax.inject.Inject

@HiltViewModel
class ScoreViewModel @Inject constructor(
    private val repository: AppRepository,
    private val matchRepository: MatchRepository
) : ViewModel() {

    private val _matches = MutableStateFlow<List<MatchEntity>>(emptyList())
    val matches: StateFlow<List<MatchEntity>> = _matches

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing

    init {
        observeMatches()
        refresh(isPullToRefresh = false)

    }

    fun refresh(isPullToRefresh: Boolean = true) {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                if (isPullToRefresh) {
                    // 1. Refresh global server config first on pull-to-refresh
                    repository.fetchAndSaveConfig { _, _ -> }
                }
                // 2. Fetch live scores using the API key from database
                repository.getApp()?.let { app ->
                    val streamingData = repository.getStreamingData(app.id).firstOrNull()
                    val apiKey = streamingData?.scores?.find { it.type == "cricket" }?.api
                    if (!apiKey.isNullOrEmpty()) {
                        matchRepository.fetchCurrentMatches(apiKey)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    private fun observeMatches() {
        viewModelScope.launch {
            matchRepository.getAllMatchesFlow().collectLatest {
                _matches.value = it
            }
        }
    }
}
