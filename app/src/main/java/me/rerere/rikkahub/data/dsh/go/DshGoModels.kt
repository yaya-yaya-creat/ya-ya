package me.rerere.rikkahub.data.dsh.go

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * dsh-go 原生插件清单（package.json 的 dshGo 段）。
 *
 * 为什么抄这套而不是继续用 client.js + WebView：
 * dsh-go 的插件界面是**声明式**的 —— 插件只声明「我要往哪插什么」和一棵 JSON
 * 视图树，App 用原生组件画出来，不执行插件代码。好处是性能好、不会因为插件
 * 写法差异崩界面、也不需要在 App 里塞 React。
 *
 * 协议见 dsh-go 的 kit-schema-manifest.schema.json（protocol v1）。
 */
@Serializable
data class DshGoManifest(
    /** 协议版本，目前恒为 1 */
    val v: Int = 1,
    /** 显示名，≤24 字 */
    val title: String? = null,
    /** 图标名 */
    val icon: String? = null,
    /** 要读的内容：draft / clipboard / message */
    val wants: List<String> = emptyList(),
    /** 图片目录 */
    val assets: String? = null,
    val contributes: DshGoContributes = DshGoContributes(),
)

@Serializable
data class DshGoContributes(
    /** 整页信息面板（侧边栏「插件」Tab 里展示），每插件最多 4 个 */
    @SerialName("panels")
    val panels: List<DshGoPanel> = emptyList(),

    /** 输入框上方的胶囊按钮，最多 2 个 */
    @SerialName("composer.actions")
    val composerActions: List<DshGoEntry> = emptyList(),

    /** 回复长按菜单项，最多 2 个 */
    @SerialName("message.actions")
    val messageActions: List<DshGoEntry> = emptyList(),

    /** 输入框上方常驻一行文字，最多 1 个 */
    @SerialName("composer.strip")
    val composerStrip: List<DshGoStrip> = emptyList(),

    /** 加号面板里的工具入口，最多 2 个 */
    @SerialName("composer.tools")
    val composerTools: List<DshGoEntry> = emptyList(),

    /** 会话信息页的操作，最多 2 个 */
    @SerialName("session.actions")
    val sessionActions: List<DshGoEntry> = emptyList(),

    /** 每轮回答的脚注，最多 1 个 */
    @SerialName("turn.note")
    val turnNote: List<DshGoEntry> = emptyList(),
)

/**
 * 面板。
 *
 * placement 决定它出现在哪：
 *   session.tab → 侧边栏的「插件」Tab（我们对齐的正是这个）
 *   features    → 功能列表
 */
@Serializable
data class DshGoPanel(
    val id: String,
    val title: String? = null,
    val icon: String? = null,
    val placement: List<String> = emptyList(),
    /** 静态视图：不依赖运行期数据时直接写在清单里 */
    val view: kotlinx.serialization.json.JsonElement? = null,
)

/** 胶囊 / 菜单项 / 工具入口的通用结构 */
@Serializable
data class DshGoEntry(
    val id: String,
    val label: String? = null,
    val icon: String? = null,
    /** 有 effect 时 App 直接执行，不回调插件 */
    val effect: String? = null,
    /** 点按要打开哪个面板 */
    val panel: String? = null,
    val requires: List<String> = emptyList(),
)

@Serializable
data class DshGoStrip(
    val id: String,
    val icon: String? = null,
    val text: String? = null,
    /** 点这条 strip 打开哪个面板 */
    val panel: String? = null,
)

object DshGoManifestParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    /**
     * 从 package.json 全文解析出 dshGo 段。
     *
     * 解析失败返回 null —— 说明这不是个 dsh-go 插件，或者清单写坏了。
     * 调用方据此退回 client.js / 纯服务端展示。
     */
    fun parse(packageJsonText: String): DshGoManifest? = runCatching {
        val root = json.parseToJsonElement(packageJsonText)
        val obj = root as? kotlinx.serialization.json.JsonObject ?: return null
        val seg = obj["dshGo"] ?: return null
        json.decodeFromJsonElement(DshGoManifest.serializer(), seg)
    }.getOrNull()
}
