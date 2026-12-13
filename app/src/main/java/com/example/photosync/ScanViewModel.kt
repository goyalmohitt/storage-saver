package com.example.photosync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val scanning: Boolean = false,
    val progress: ScanProgress? = null,
    val stats: IndexStats? = null,
    val error: String? = null,
)

class ScanViewModel(app: Application) : AndroidViewModel(app) {

    private val db = IndexDb(app)
    private val scanner = MediaScanner(app, db)
    private val _state = MutableStateFlow(UiState())
    private var scanJob: Job? = null

    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { refreshStats() }
    }

    fun startScan() {
        if (scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            _state.update { it.copy(scanning = true, progress = null, error = null) }
            try {
                scanner.scan { progress -> _state.update { it.copy(progress = progress) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                withContext(NonCancellable) { refreshStats() }
                _state.update { it.copy(scanning = false) }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
    }

    private suspend fun refreshStats() {
        val stats = withContext(Dispatchers.IO) { db.stats() }
        _state.update { it.copy(stats = stats) }
    }

    override fun onCleared() {
        db.close()
    }
}
