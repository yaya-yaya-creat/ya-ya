package me.rerere.rikkahub.data.dsh

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 插件「是否需要 DSH 引擎」的本地记录。
 *
 * 市场数据里不带依赖信息，只有在装的时候我们能读到 package.json。
 * 所以第一次安装时把分析结果记下来，之后在市场列表里直接标出
 * 「需引擎 · 功能受限」，避免装完才发现是空壳。
 */
object DshEngineRisk {
    private val _risk = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val risk: StateFlow<Map<String, Boolean>> = _risk.asStateFlow()

    fun note(pluginName: String, needsEngine: Boolean) {
        if (pluginName.isBlank()) return
        _risk.value = _risk.value + (pluginName to needsEngine)
    }

    fun isRisky(pluginName: String): Boolean = _risk.value[pluginName] == true

    /** 市场数据没有依赖信息时的启发式判断：能力标签里带这些的，通常要引擎 */
    fun heuristic(capabilities: List<String>): Boolean =
        capabilities.any { c ->
            val n = c.lowercase()
            n.contains("ui-command") || n == "commands" || n.contains("cordis") || n.contains("service")
        }
}
