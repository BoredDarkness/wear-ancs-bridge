package io.github.boreddarkness.wearancs.wear

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** App-wide state shared between the service and the UI. */
object BridgeState {

    enum class Status { STOPPED, ADVERTISING, CONNECTED, BONDING, READY, ERROR }

    private const val TAG = "AncsBridge"
    private const val MAX_LOG_LINES = 100
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

    private val _status = MutableStateFlow(Status.STOPPED)
    val status: StateFlow<Status> = _status

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    fun setStatus(status: Status) {
        if (_status.value == status) return
        _status.value = status
        log("Status → $status")
    }

    fun log(message: String) {
        Log.i(TAG, message)
        val line = "${LocalTime.now().format(timeFormat)} $message"
        _log.update { (listOf(line) + it).take(MAX_LOG_LINES) }
    }
}
