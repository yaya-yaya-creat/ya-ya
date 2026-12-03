package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context

/**
 * 文件类工具的「一次授权、永久生效」记录。
 *  - 本 App 私有目录：写、删 —— 问一次，之后不再问
 *  - 外部存储（/sdcard）：写 —— 问一次，之后不再问
 *  - 外部存储删除 —— 每次都问
 */
internal class FileToolGrants(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("file_tool_grants", Context.MODE_PRIVATE)

    fun isGranted(key: String): Boolean = prefs.getBoolean(key, false)

    fun grant(key: String) {
        prefs.edit().putBoolean(key, true).apply()
    }

    companion object {
        const val APP_WRITE = "app_write"
        const val APP_DELETE = "app_delete"
        const val APP_EXPORT = "app_export"
        const val DEVICE_WRITE = "device_write"
    }
}
