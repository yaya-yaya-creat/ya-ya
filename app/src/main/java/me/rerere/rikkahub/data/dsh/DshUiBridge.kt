package me.rerere.rikkahub.data.dsh

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 插件与会话之间的桥。
 *
 * 1. 面板 -> 输入框：ctx.ui.fillInput / sendMessage
 * 2. 面板 -> 宿主：ctx.conversation.read（宿主把最近消息放这里）
 * 3. 输入框 -> 插件命令：/name args 的运行入口（runner 由 DshPluginHost 注入）
 */
object DshUiBridge {
    /** 待写入输入框的文本 */
    val pendingInsert = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** 面板提示事件 */
    val pendingToast = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** 最近几条消息（面板读会话时用） */
    @Volatile
    var lastMessages: List<String> = emptyList()

    /** 插件注册的斜杠命令 */
    private val _commands = MutableStateFlow<List<DshCommandInfo>>(emptyList())
    val commands: StateFlow<List<DshCommandInfo>> = _commands.asStateFlow()

    fun publishCommands(list: List<DshCommandInfo>) {
        _commands.value = list
    }

    /** 由 DshPluginHost 注入：执行插件命令 */
    @Volatile
    var runner: (suspend (String, String) -> String)? = null

    /** 命令执行结果 */
    val pendingResult = MutableSharedFlow<String>(extraBufferCapacity = 8)

    fun requestInsert(text: String) {
        if (text.isBlank()) return
        pendingInsert.tryEmit(text)
    }

    fun requestToast(text: String) {
        if (text.isBlank()) return
        pendingToast.tryEmit(text)
    }

    fun requestResult(text: String) {
        pendingResult.tryEmit(if (text.isBlank()) "（无输出）" else text)
    }
}
