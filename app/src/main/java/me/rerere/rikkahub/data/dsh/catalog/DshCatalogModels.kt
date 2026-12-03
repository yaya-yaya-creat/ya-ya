package me.rerere.rikkahub.data.dsh.catalog

import kotlinx.serialization.Serializable

/** 本地双语文本 */
@Serializable
data class CatalogText(
    val en: String = "",
    val zh: String = "",
) {
    fun pick(): String = zh.ifBlank { en }
}

/** 目录里的一个插件条目 */
@Serializable
data class CatalogPlugin(
    val name: String = "",
    val owner: String = "",
    val url: String = "",
    val page: String = "",
    val category: String = "",
    val description: CatalogText = CatalogText(),
    val npm: String? = null,
    val version: String? = null,
    val stars: Int? = null,
    val capabilities: List<String> = emptyList(),
    val install: String = "",
    val icon: String? = null,
    val screenshots: List<String> = emptyList(),
) {
    /** 唯一键：用 owner/name 组合，避免不同 owner 同名冲突 */
    val id: String get() = if (owner.isBlank()) name else "$owner/$name"

    /**
     * 从 install 命令里解析出安装源。
     *
     * 目录里的 install 字段格式比想象中杂，实测见过这些：
     *   "dsh plugin --profile web add dsh-living"
     *   "dsh plugin --profile web add github:owner/repo"
     *   "dsh plugin --profile web add -w \"https://github.com/.../releases/download/v0.2.2/x.tgz\""
     *   "dsh plugin --profile web add @scope/pkg"
     *
     * 所以不能简单 substringAfter("add ")。解析顺序：
     *   1. 有 npm 字段 → 直接用（最可靠）
     *   2. install 里有 http(s) 链接 → 按链接类型分（release tgz / codeload zip / 其他 tgz）
     *   3. install 里有 "github:" → GitHub 仓库
     *   4. 取最后一个非 flag token → 当 npm 包名
     */
    val installSpec: InstallSpec?
        get() {
            // 1. npm 字段优先
            npm?.takeIf { it.isNotBlank() }?.let { return InstallSpec.Npm(it) }

            // 2. http(s) 链接
            val link = URL_REGEX.find(install)?.value?.trim('"', '\'', ' ')
            android.util.Log.d(
                "CatalogPlugin",
                "parsing [" + name + "] install.len=" + install.length +
                    " link=" + (link ?: "NULL"),
            )
            if (!link.isNullOrBlank()) {
                return when {
                    link.contains("/releases/download/") && link.endsWith(".tgz") -> InstallSpec.TgzUrl(link)
                    link.contains("codeload.github.com") -> InstallSpec.GitHub(
                        extractGitHubRepo(link) ?: return null
                    )
                    link.endsWith(".tgz") || link.endsWith(".tar.gz") -> InstallSpec.TgzUrl(link)
                    else -> InstallSpec.TgzUrl(link)
                }
            }

            // 3. github:owner/repo
            val idx = install.indexOf("github:")
            if (idx >= 0) {
                val repo = install.substring(idx + 7).trim().substringBefore(" ").trim('"', '\'')
                if (repo.isNotBlank() && repo.contains("/")) return InstallSpec.GitHub(repo)
            }

            // 4. 最后一个非 flag token（排除 -w / --profile / web / add 这类）
            val tokens = install.split(" ").map { it.trim('"', '\'', ' ') }.filter { it.isNotBlank() }
            val pkg = tokens.lastOrNull { t ->
                !t.startsWith("-") && t != "dsh" && t != "plugin" &&
                    t != "add" && t != "web" && t != "profile"
            }
            return pkg?.takeIf { it.contains("/") || it.contains("@") || it.contains(".") }?.let { InstallSpec.Npm(it) }
        }

    /** 从 codeload 链接里提取 owner/repo */
    private fun extractGitHubRepo(link: String): String? {
        // https://codeload.github.com/owner/repo/zip/refs/heads/main
        val after = link.substringAfter("codeload.github.com/", "")
        val parts = after.split("/")
        return if (parts.size >= 2) parts[0] + "/" + parts[1] else null
    }

    companion object {
        // 注意：不能用 raw string（三引号），raw string 里的 \s 是字面反斜杠+s，
        // 会让字符类误排除字母 s —— 而 URL 里全是 https 的 s，导致一个都匹配不到。
        private val URL_REGEX = Regex("https?://[^\\s\"']+")
    }
}

sealed class InstallSpec {
    /** GitHub 仓库，格式 owner/repo，走 codeload zip */
    data class GitHub(val repo: String) : InstallSpec()

    /** npm 包名，走 registry tarball */
    data class Npm(val pkg: String) : InstallSpec()

    /** 任意 .tgz 直链（GitHub Releases 等），直接下载解压 */
    data class TgzUrl(val url: String) : InstallSpec()
}

/** 目录文件头 */
@Serializable
data class CatalogRoot(
    val name: String = "",
    val url: String = "",
    val updated: String = "",
    val count: Int = 0,
    val categories: Map<String, CatalogText> = emptyMap(),
    val plugins: List<CatalogPlugin> = emptyList(),
)

/** 本地缓存元信息 */
@Serializable
data class CatalogMeta(
    /** 目录版本号，来自 npm 的 dist-tags.latest，如 2026.1126.27880 */
    val version: String = "",
    /** 本地文件写入时间（毫秒） */
    val downloadedAt: Long = 0,
    /** 条目数，用于完整性校验 */
    val count: Int = 0,
)

/** 解析用 Json 实例：容忍未知字段，缺字段用默认值 */
internal val CatalogJson = kotlinx.serialization.json.Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}
