package me.rerere.rikkahub.data.dsh

import kotlinx.serialization.json.JsonElement

/** DSH 插件宿主的运行状态 */
enum class DshHostPhase { STOPPED, STARTING, RUNNING, FAILED }

/**
 * 宿主状态。
 *
 * 用「enum + 字段」而不是 sealed class：sealed 的 object 成员会生成
 * DshHostState$STOPPED 这样的嵌套类，R8 打开时实测抛 NoClassDefFoundError。
 * enum 是 JVM 原生类型，混淆不会丢。
 */
data class DshHostState(
    val phase: DshHostPhase = DshHostPhase.STOPPED,
    val pid: Long = 0L,
    val exitCode: Int = 0,
    val reason: String = "",
) {
    val isRunning: Boolean get() = phase == DshHostPhase.RUNNING
    val isStarting: Boolean get() = phase == DshHostPhase.STARTING

    companion object {
        val STOPPED = DshHostState(DshHostPhase.STOPPED)
        val Starting = DshHostState(DshHostPhase.STARTING)
        fun running(pid: Long) = DshHostState(DshHostPhase.RUNNING, pid = pid)
        fun stopped(code: Int) = DshHostState(DshHostPhase.STOPPED, exitCode = code)
        fun failed(reason: String) = DshHostState(DshHostPhase.FAILED, reason = reason)
    }
}

/** 插件上报给宿主的事件 */
sealed class DshHostEvent {
    /** 插件注册了一段系统提示词（对应 ctx.systemPrompt.section） */
    data class SystemPromptSection(
        val pluginId: String,
        val name: String,
        val order: Int,
        val text: String,
    ) : DshHostEvent()

    /** 插件注销提示词段 */
    data class SystemPromptRemove(val pluginId: String, val name: String) : DshHostEvent()

    /** 插件注册了一个工具（对应 ctx.tools.register） */
    data class ToolRegistered(
        val pluginId: String,
        val name: String,
        val description: String,
        val parameters: JsonElement?,
    ) : DshHostEvent()

    data class ToolUnregistered(val pluginId: String, val name: String) : DshHostEvent()

    /** 插件请求往 UI 插槽塞组件（对应 ctx.slots.register） */
    data class SlotRegistered(
        val pluginId: String,
        val slotName: String,
        val id: String,
        val order: Int,
    ) : DshHostEvent()

    /** 插件注册了自定义 LLM 提供商（对应 ctx.llm.registerAdapter） */
    data class LlmAdapterRegistered(
        val pluginId: String,
        val routes: List<String>,
    ) : DshHostEvent()

    /** 插件加载完成 */
    data class PluginLoaded(val pluginId: String, val name: String, val dir: String) : DshHostEvent()

    data class PluginUnloaded(val pluginId: String) : DshHostEvent()
}

/** 插件往宿主界面注册的一个槽位（对应 ctx.slots.register） */
data class DshSlotInfo(
    /** 槽位名，如 conversation.input.dock */
    val slotName: String,
    /** 插件给的唯一 id，如 fujiang-armor:badge */
    val id: String,
    /** 排序权重，小的在前 */
    val order: Int = 0,
    /** 是哪个插件注册的 */
    val pluginId: String = "",
)

/**
 * 当前已加载插件的概要。
 *
 * 除了 id/name/dir 这三样能直接从插件消息里拿到的，其余都是从插件的
 * package.json 的 dsh 段读出来的 —— 插件面板要靠它展示版本、权限、
 * 声明了哪些槽位、注入了哪些提示词段、注册了哪些工具。
 */
data class DshPluginInfo(
    val id: String,
    val name: String,
    val dir: String,
    val enabled: Boolean = true,
    /** 插件版本，来自 package.json */
    val version: String = "",
    /** 一句话说明 */
    val description: String = "",
    /** 声明的系统权限，逗号分隔的自然语言 */
    val permissions: String = "",
    /** 是否带客户端脚本（有的话才可能往界面塞东西） */
    val hasClient: Boolean = false,
    /** 客户端脚本相对路径 */
    val clientPath: String = "",
    /** 实际注册上的界面槽位（运行期收集，不是声明） */
    val slots: List<DshSlotInfo> = emptyList(),
    /** 实际注册上的提示词段名 */
    val promptSections: List<String> = emptyList(),
    /** 实际注册上的工具名 */
    val tools: List<String> = emptyList(),
    /** 加载失败原因，空串表示正常 */
    val failure: String = "",
    /** dsh-go 原生插件清单（package.json 的 dshGo 段），没有就是纯 cordis 插件 */
    val goManifest: me.rerere.rikkahub.data.dsh.go.DshGoManifest? = null,
    /** 面板视图：panelId → 视图树。清单里没写 view 时由插件运行期产出 */
    val goPanelViews: Map<String, kotlinx.serialization.json.JsonObject> = emptyMap(),
)
