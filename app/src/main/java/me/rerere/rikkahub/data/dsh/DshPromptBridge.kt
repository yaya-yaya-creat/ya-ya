package me.rerere.rikkahub.data.dsh

/**
 * 插件提示词桥：插件加载后，把它 prompts 目录下的 md 内容放这里，
 * 由聊天侧在组装系统提示词时读取。
 *
 * 注意：APK 不内置任何提示词文本，内容一律来自用户从插件市场安装的插件。
 */
object DshPromptBridge {
    @Volatile
    var pluginPrompt: String? = null
}
