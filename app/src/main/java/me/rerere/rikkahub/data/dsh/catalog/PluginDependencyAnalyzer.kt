package me.rerere.rikkahub.data.dsh.catalog

import android.util.Log
import java.io.File

private const val TAG = "PluginDependency"

/**
 * 插件依赖分类。
 *
 * 实测发现 DSH 插件分三类：
 *
 * 1. 纯 ctx 型（如 fujiang-armor）
 *    只用 ctx.systemPrompt / ctx.tools 这些宿主注入的接口，
 *    package.json 要么没有 dependencies，要么只有普通 npm 包。
 *    → 能直接跑，普通依赖 npm install 即可。
 *
 * 2. 依赖 DSH 引擎型（如 dsh-molecular-viewer）
 *    顶层就 import { ... } from "@deepseek-ai/dsh-tools"，
 *    这些包提供的是引擎 API 的契约，真实实现由 DSH 内核注入。
 *    我们只有 host-shim，没有那套内核，所以 import 必然失败。
 *    → 暂时装不了，要如实告诉用户。
 *
 * 3. 需要额外运行时型（如 dsh-our-free-model 需要 Bun）
 *    能加载，但部分功能降级。
 *    → 装着能用，功能受限。
 */
enum class PluginRuntimeClass(val label: String) {
    /** 能直接跑 */
    PURE_CTX("可直接运行"),

    /** 依赖 DSH 引擎包，暂时跑不了 */
    NEEDS_DSH_ENGINE("需要 DSH 引擎"),

    /** 需要额外运行时（Bun 等） */
    NEEDS_EXTRA_RUNTIME("需要额外运行时"),
}

data class DependencyReport(
    val runtimeClass: PluginRuntimeClass,
    /** 普通 npm 依赖，会被自动装 */
    val npmDependencies: List<String> = emptyList(),
    /** DSH 引擎包，我们提供不了 */
    val engineDependencies: List<String> = emptyList(),
    /** 特殊运行时提示（如 Bun） */
    val extraRuntimeHint: String = "",
) {
    /**
     * 现在一律允许安装。
     *
     * 之前依赖 @deepseek-ai 引擎包的插件会被直接拒装，但市场的插件几乎都带这层依赖，
     * 结果是"市场里一大半装不了"。改成：照装，装完补一套 stub 包让 import 不炸，
     * 能跑多少看插件自己用到了多少引擎能力（纯 UI 插件基本能用）。
     */
    val canInstall: Boolean get() = true
}

/**
 * 读插件的 package.json，判断它需要什么。
 *
 * 这是静态分析：只看 package.json 的 dependencies 字段，
 * 不执行任何插件代码。所以对未知插件也安全。
 */
object PluginDependencyAnalyzer {

    /** DSH 引擎包的命名前缀，这些我们提供不了 */
    private val ENGINE_PREFIXES = listOf(
        "@deepseek-ai/dsh",
        "@deepseek-ai/cordis",
        "@deepseek-ai/cosmokit",
    )

    /** 已知需要额外运行时的包 */
    private val RUNTIME_HINTS = mapOf(
        "bun" to "需要 Bun 运行时",
        "@oven/bun" to "需要 Bun 运行时",
    )

    fun analyze(pluginDir: File): DependencyReport {
        val pkgJson = File(pluginDir, "package.json")
        if (!pkgJson.exists()) {
            // 没有 package.json 的一律当纯 ctx 处理（老式插件）
            return DependencyReport(PluginRuntimeClass.PURE_CTX)
        }

        val text = runCatching { pkgJson.readText() }.getOrNull()
            ?: return DependencyReport(PluginRuntimeClass.PURE_CTX)

        val deps = extractDependencyKeys(text)
        if (deps.isEmpty()) {
            return DependencyReport(PluginRuntimeClass.PURE_CTX)
        }

        // 分流
        val engine = deps.filter { d -> ENGINE_PREFIXES.any { d.startsWith(it) } }
        val runtimeHint = deps.firstNotNullOfOrNull { RUNTIME_HINTS[it] }.orEmpty()
        val npm = deps.filter { it !in engine && it !in RUNTIME_HINTS.keys }

        val cls = when {
            engine.isNotEmpty() -> PluginRuntimeClass.NEEDS_DSH_ENGINE
            runtimeHint.isNotEmpty() -> PluginRuntimeClass.NEEDS_EXTRA_RUNTIME
            else -> PluginRuntimeClass.PURE_CTX
        }

        Log.d(TAG, "analyzed: cls=" + cls + " engine=" + engine.size + " npm=" + npm.size)
        return DependencyReport(
            runtimeClass = cls,
            npmDependencies = npm,
            engineDependencies = engine,
            extraRuntimeHint = runtimeHint,
        )
    }

    /**
     * 从 package.json 文本里抽出 dependencies / peerDependencies 的 key。
     *
     * 不引入 JSON 解析器，因为插件的 package.json 偶尔带注释和尾逗号，
     * 严格 JSON 会失败。用宽松正则扫关键段即可。
     */
    private fun extractDependencyKeys(text: String): List<String> {
        val keys = mutableSetOf<String>()
        val sectionRegex = Regex(
            "\"((?:peer)?[Dd]ependencies)\"\\s*:\\s*\\{([^}]*)\\}",
            RegexOption.DOT_MATCHES_ALL,
        )
        val keyRegex = Regex("\"([^\"]+)\"\\s*:\\s*\"[^\"]*\"")
        sectionRegex.findAll(text).forEach { m ->
            keyRegex.findAll(m.groupValues[2]).forEach { k ->
                keys.add(k.groupValues[1])
            }
        }
        return keys.toList()
    }
}