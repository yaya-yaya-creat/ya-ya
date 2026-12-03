package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import me.rerere.rikkahub.data.dsh.catalog.CatalogPlugin
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus

/**
 * 插件详情页。
 *
 * 展示：图标、完整双语描述、分类、能力标签、星数、版本、作者、
 * 仓库地址、安装命令、截图。
 *
 * 图片来源是 GitHub raw，国内直连不通，所以统一走 gh-proxy 镜像再加到 URL 前。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DshPluginDetailPage(
    plugin: CatalogPlugin,
    installed: Boolean,
    busy: Boolean,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
    onBack: () -> Unit = {},
) {
    // 系统返回键：回到插件市场列表，而不是退出整个插件页面（原来会直接弹回设置页）
    androidx.activity.compose.BackHandler { onBack() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    // 进详情页就现拉 package.json 分析依赖：先给结论，别等装完才发现是空壳
    val engineRisk by me.rerere.rikkahub.data.dsh.DshEngineRisk.risk
        .collectAsStateWithLifecycle()
    LaunchedEffect(plugin.id) {
        me.rerere.rikkahub.data.dsh.catalog.DshDependencyProbe.probe(plugin)
    }
    val needsEngine: Boolean = engineRisk[plugin.name] == true ||
        me.rerere.rikkahub.data.dsh.DshEngineRisk.heuristic(plugin.capabilities)
    LaunchedEffect(plugin.id, needsEngine) {
        if (needsEngine) snackbar.showSnackbar("该插件依赖 DSH 引擎能力，装上只能部分生效")
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(plugin.name) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------- 头部：图标 + 基本信息 ----------
            item {
                CardGroup {
                    item(
                        leadingContent = {
                            plugin.icon?.let { url ->
                                AsyncImage(
                                    model = mirror(url),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        },
                        headlineContent = { Text(plugin.name, style = MaterialTheme.typography.titleMedium) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    buildString {
                                        append(plugin.owner)
                                        plugin.version?.let { append(" · v").append(it) }
                                        plugin.stars?.let { append(" · ★").append(it) }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    plugin.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        trailingContent = {
                            when {
                                busy -> CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                installed -> OutlinedButton(onClick = onUninstall) { Text("卸载") }
                                else -> Button(onClick = onInstall) { Text("安装") }
                            }
                        },
                    )
                }
            }

            // ---------- 描述 ----------
            item {
                CardGroup(title = { Text("描述") }) {
                    item(
                        headlineContent = {
                            Text(plugin.description.pick(), style = MaterialTheme.typography.bodyMedium)
                        },
                    )
                }
            }

            // ---------- 能力 ----------
            if (plugin.capabilities.isNotEmpty()) {
                item {
                    CardGroup(title = { Text("能力与权限") }) {
                        item(
                            headlineContent = {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(plugin.capabilities) { cap ->
                                        Box(
                                            modifier = Modifier
                                                .background(
                                                    MaterialTheme.colorScheme.secondaryContainer,
                                                    RoundedCornerShape(5.dp),
                                                )
                                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                        ) {
                                            Text(
                                                cap,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                }
                            },
                            supportingContent = {
                                Text(
                                    "这些是插件运行时会用到的系统能力，装之前请留意。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            }

            // ---------- 截图 ----------
            if (plugin.screenshots.isNotEmpty()) {
                item {
                    Text("截图", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp))
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(plugin.screenshots) { url ->
                            AsyncImage(
                                model = mirror(url),
                                contentDescription = null,
                                modifier = Modifier
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    }
                }
            }

            // ---------- 安装信息 ----------
            item {
                CardGroup(title = { Text("安装信息") }) {
                    item(
                        headlineContent = { Text("仓库") },
                        supportingContent = {
                            Text(
                                plugin.url,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                    )
                    item(
                        headlineContent = { Text("原始安装命令") },
                        supportingContent = {
                            Text(
                                plugin.install.ifBlank { "(无)" },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                    )
                    if (plugin.page.isNotBlank()) {
                        item(
                            headlineContent = { Text("插件页") },
                            supportingContent = {
                                Text(
                                    plugin.page,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            },
                        )
                    }
                }
            }

            item { Text("", modifier = Modifier.padding(bottom = 24.dp)) }
        }
    }
}

/** GitHub raw 资源统一走镜像；非 GitHub 的直接返回 */
private fun mirror(url: String): String = when {
    url.contains("raw.githubusercontent.com") -> "https://gh-proxy.com/" + url
    url.contains("github.com") && url.contains("/blob/") ->
        "https://gh-proxy.com/" + url.replace("/blob/", "/raw/")
    else -> url
}
