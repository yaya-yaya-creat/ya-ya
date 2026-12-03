package me.rerere.rikkahub.ui.components.dshgo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import me.rerere.rikkahub.data.dsh.go.DshTone
import me.rerere.rikkahub.data.dsh.go.arr
import me.rerere.rikkahub.data.dsh.go.bool
import me.rerere.rikkahub.data.dsh.go.children
import me.rerere.rikkahub.data.dsh.go.float
import me.rerere.rikkahub.data.dsh.go.int
import me.rerere.rikkahub.data.dsh.go.obj
import me.rerere.rikkahub.data.dsh.go.str
import me.rerere.rikkahub.data.dsh.go.tone

/**
 * dsh-go 视图渲染器。
 *
 * 把插件声明的 JSON 视图树画成原生 Compose 界面 —— 不跑 WebView、不执行
 * 插件代码，这是 dsh-go 那套声明式插件的核心。插件声明什么就画什么，
 * 认不出的节点整段跳过（插件写得再野也崩不了界面）。
 *
 * 节点类型见 kit-schema-view.schema.json：42 种，这里覆盖面板最常用的那批。
 * 没实现的类型不报错、不占位，避免出现一堆「未知组件」把面板撑乱。
 *
 * @param onAction 视图里按钮/行/选项被点时回调，参数是 action id
 */
@Composable
fun DshGoView(
    node: JsonObject,
    modifier: Modifier = Modifier,
    onAction: (String) -> Unit = {},
) {
    when (node.str("type")) {
        "stack" -> DshGoStack(node, modifier, onAction)
        "row" -> DshGoRow(node, modifier, onAction)
        "text" -> DshGoText(node, modifier)
        "metric" -> DshGoMetric(node, modifier)
        "chart" -> DshGoChartHint(node, modifier)
        "callout" -> DshGoCallout(node, modifier, onAction)
        "steps" -> DshGoSteps(node, modifier)
        "keyValue" -> DshGoKeyValue(node, modifier)
        "progress" -> DshGoProgress(node, modifier)
        "list" -> DshGoList(node, modifier, onAction)
        "table" -> DshGoTable(node, modifier)
        "actions" -> DshGoActions(node, modifier, onAction)
        "badge", "tag" -> DshGoBadge(node, modifier)
        "codeBlock" -> DshGoCode(node, modifier)
        "divider" -> HorizontalDivider(modifier.fillMaxWidth().padding(vertical = 4.dp))
        "spacer" -> {
            val h = when (node.str("size").uppercase()) {
                "S" -> 4.dp
                "L" -> 16.dp
                else -> 8.dp
            }
            Box(modifier.height(h))
        }
        "emptyState" -> DshGoEmpty(node, modifier)
        "sections", "sectionsV2" -> DshGoSections(node, modifier, onAction)
        "container", "containerV2" -> DshGoContainer(node, modifier, onAction)
        "gallery" -> DshGoGalleryHint(node, modifier)
        else -> Unit // 未实现的节点静默跳过
    }
}

// ---------------- 布局 ----------------

@Composable
private fun DshGoStack(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(node.spacingDp()),
    ) {
        node.children().forEach { DshGoView(it, onAction = onAction) }
    }
}

@Composable
private fun DshGoRow(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(node.spacingDp()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        node.children().forEach { child ->
            // row 里每项均分，避免长文本把某一项挤没
            Box(Modifier.weight(1f)) { DshGoView(child, onAction = onAction) }
        }
    }
}

@Composable
private fun DshGoSections(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        node.arr("sections").ifEmpty { node.children() }.forEach { sec ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sec.str("title").takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                sec.children().forEach { DshGoView(it, onAction = onAction) }
            }
        }
    }
}

@Composable
private fun DshGoContainer(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(node.spacingDp()),
        ) {
            node.str("title").takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.titleSmall)
            }
            node.children().forEach { DshGoView(it, onAction = onAction) }
        }
    }
}

// ---------------- 文本 ----------------

@Composable
private fun DshGoText(node: JsonObject, modifier: Modifier) {
    val tone = node.tone()
    val style = when (node.obj("style")?.str("size")) {
        "display" -> MaterialTheme.typography.headlineMedium
        "title" -> MaterialTheme.typography.titleLarge
        "subtitle" -> MaterialTheme.typography.titleMedium
        "caption" -> MaterialTheme.typography.labelSmall
        "mono" -> MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        else -> MaterialTheme.typography.bodyMedium
    }
    Text(
        text = node.str("text"),
        modifier = modifier,
        style = style,
        color = tone.color(MaterialTheme.colorScheme.onSurface),
        overflow = TextOverflow.Ellipsis,
        maxLines = node.int("maxLines", 0).takeIf { it > 0 } ?: Int.MAX_VALUE,
    )
}

@Composable
private fun DshGoCode(node: JsonObject, modifier: Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            node.str("code").ifBlank { node.str("text") },
            Modifier.padding(10.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
        )
    }
}

// ---------------- 数据 ----------------

@Composable
private fun DshGoMetric(node: JsonObject, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            node.str("value"),
            style = MaterialTheme.typography.headlineSmall,
            color = node.tone().color(MaterialTheme.colorScheme.primary),
        )
        Text(
            node.str("label"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        node.str("caption").takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DshGoCallout(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    val tone = node.tone()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = tone.container(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            node.str("title").takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleSmall,
                    color = tone.color(MaterialTheme.colorScheme.onSurface),
                )
            }
            node.str("text").takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            node.children().forEach { DshGoView(it, onAction = onAction) }
        }
    }
}

@Composable
private fun DshGoSteps(node: JsonObject, modifier: Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.arr("items").forEach { item ->
            val status = item.str("status")
            val mark = when (status) {
                "done" -> "✓"
                "failed" -> "✗"
                "current" -> "●"
                else -> "○"
            }
            val markColor = when (status) {
                "done" -> MaterialTheme.colorScheme.primary
                "failed" -> MaterialTheme.colorScheme.error
                "current" -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.outline
            }
            Row(verticalAlignment = Alignment.Top) {
                Text(mark, Modifier.width(18.dp), color = markColor, style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.weight(1f)) {
                    Text(item.str("title"), style = MaterialTheme.typography.bodyMedium)
                    item.str("subtitle").takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DshGoKeyValue(node: JsonObject, modifier: Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.arr("items").forEach { item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.str("key").ifBlank { item.str("label") },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    item.str("value"),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
            }
        }
    }
}

@Composable
private fun DshGoProgress(node: JsonObject, modifier: Modifier) {
    val max = node.float("max", 100f).takeIf { it > 0f } ?: 100f
    val value = node.float("value", 0f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        node.str("label").takeIf { it.isNotBlank() }?.let {
            Row(Modifier.fillMaxWidth()) {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(
                    (value / max * 100).toInt().toString() + "%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LinearProgressIndicator(
            progress = { (value / max).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        node.str("caption").takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DshGoList(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        node.arr("items").forEach { item ->
            val action = item.str("action")
            Surface(
                onClick = { if (action.isNotBlank()) onAction(action) },
                shape = RoundedCornerShape(8.dp),
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.str("title"), style = MaterialTheme.typography.bodyMedium)
                        item.str("subtitle").takeIf { it.isNotBlank() }?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    item.str("trailing").takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = item.tone().color(MaterialTheme.colorScheme.onSurfaceVariant),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DshGoTable(node: JsonObject, modifier: Modifier) {
    val columns = node.arr("columns")
    val rows = node.arr("rows")
    Column(modifier.fillMaxWidth()) {
        if (columns.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                columns.forEach { col ->
                    Text(
                        col.str("label").ifBlank { col.str("title") },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            HorizontalDivider()
        }
        rows.forEach { row ->
            val cells = row.arr("cells").ifEmpty { row.arr("values") }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                cells.forEach { cell ->
                    Text(
                        cell.str("text").ifBlank { cell.str("value") }.ifBlank { cell.toString() },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DshGoChartHint(node: JsonObject, modifier: Modifier) {
    // 图表先给数值摘要：完整绘图留给后续版本，至少让数字看得见
    val cats = node.arr("categories")
    val series = node.arr("series")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        node.str("caption").takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        series.forEach { s ->
            val values = s.arr("values")
            Text(
                s.str("name") + "：" + values.joinToString(", ") { it.str("value") },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (series.isEmpty() && cats.isNotEmpty()) {
            Text(
                cats.joinToString(", ") { it.str("value") },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------------- 交互 ----------------

@Composable
private fun DshGoActions(node: JsonObject, modifier: Modifier, onAction: (String) -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        node.arr("items").forEach { item ->
            val action = item.str("action")
            val primary = item.str("style") == "primary"
            Surface(
                onClick = { if (action.isNotBlank()) onAction(action) },
                shape = RoundedCornerShape(8.dp),
                color = if (primary) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    item.str("label"),
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (primary) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun DshGoBadge(node: JsonObject, modifier: Modifier) {
    val tone = node.tone()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = tone.container(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Text(
            node.str("text").ifBlank { node.str("label") },
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = tone.color(MaterialTheme.colorScheme.onSurface),
        )
    }
}

@Composable
private fun DshGoEmpty(node: JsonObject, modifier: Modifier) {
    Box(
        modifier.fillMaxWidth().padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                node.str("title").ifBlank { "暂无内容" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            node.str("text").takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun DshGoGalleryHint(node: JsonObject, modifier: Modifier) {
    val count = node.arr("items").size
    Text(
        "（" + count + " 张图）",
        modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ---------------- 样式辅助 ----------------

private fun JsonObject.spacingDp() = when (str("style").let { obj("style")?.str("gap") ?: str("gap") }.uppercase()) {
    "S" -> 4.dp
    "L" -> 14.dp
    else -> 8.dp
}

@Composable
private fun DshTone.color(fallback: Color): Color = when (this) {
    DshTone.GOOD -> MaterialTheme.colorScheme.primary
    DshTone.WARN -> MaterialTheme.colorScheme.tertiary
    DshTone.BAD -> MaterialTheme.colorScheme.error
    DshTone.INFO -> MaterialTheme.colorScheme.secondary
    DshTone.MUTED -> MaterialTheme.colorScheme.onSurfaceVariant
    DshTone.NONE -> fallback
}

@Composable
private fun DshTone.container(fallback: Color): Color = when (this) {
    DshTone.GOOD -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    DshTone.WARN -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
    DshTone.BAD -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
    DshTone.INFO -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
    else -> fallback
}
