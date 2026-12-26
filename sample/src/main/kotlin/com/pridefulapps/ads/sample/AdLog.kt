package com.pridefulapps.ads.sample

import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What happened to the ads, newest first. The test screen shows it, so nobody needs logcat. */
object AdLog {

    private const val MAX_LINES = 50

    private val _lines = MutableStateFlow(emptyList<String>())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun add(line: String) {
        val time = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date())
        _lines.update { (listOf("$time  $line") + it).take(MAX_LINES) }
    }

    fun addEvent(name: String, params: Map<String, Any>) {
        val details = listOf("ad_type", "ad_size", "error_code", "reason", "reward_amount").mapNotNull { params[it] }
        add("$name: ${details.joinToString()}")
    }

    fun clear() {
        _lines.value = emptyList()
    }
}
