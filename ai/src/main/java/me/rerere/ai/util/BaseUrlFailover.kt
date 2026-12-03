package me.rerere.ai.util

/**
 * 多 Base URL 工具：baseUrl 字段允许填多个（换行或逗号分隔）。
 *
 * 语义（按需求定稿）：
 *  - 一次只用“用户选中的那一个”（select），失败不自动轮换，由用户在设置里手选；
 *  - first 只给不方便读 index 的路径用（Claude/Google 的少量调用），取第一个。
 */
object BaseUrlFailover {
    private val SPLIT = Regex("[\\s,]+")

    fun candidates(raw: String): List<String> =
        raw.split(SPLIT).map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }.distinct()

    /** 取用户选中的地址（越界自动收敛到最近的一个） */
    fun select(raw: String, index: Int): String {
        val list = candidates(raw)
        if (list.isEmpty()) return raw.trim()
        return list[index.coerceIn(0, list.size - 1)]
    }

    /** 取第一个地址 */
    fun first(raw: String): String = candidates(raw).firstOrNull() ?: raw.trim()
}
