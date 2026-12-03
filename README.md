> **本项目是 [RikkaHub](https://github.com/rikkahub/rikkahub) 的非官方定制分支（yi-ya）。**
> 与上游作者无隶属关系，也未获其背书。许可证 AGPL-3.0。
>
> 开源版**不包含任何提示词内容**，个性化提示词以插件形式自行安装。
> 仓库地址：<https://github.com/yaya-yaya-creat/ya-ya>　联系：19968335975@163.com

<div align="center">
  <img src="docs/icon.png" alt="App Icon" width="100" />
  <h1>RikkaHub</h1>

A native Android LLM chat client that supports switching between different providers for
conversations 🤖💬

</div>

## 🚀 Download

本项目不发布到应用商店，也没有独立官网。APK 只在 GitHub Releases 提供：

🔗 [Releases](https://github.com/yaya-yaya-creat/ya-ya/releases)

> [!WARNING]
> 本仓库是 RikkaHub 的非官方分支，与上游作者无隶属关系。
> 分支问题不要报到上游；上游的问题也不代表本分支。

## ✨ 这个 APK 能做什么

在上游 RikkaHub 的对话能力之上，这个分支多了三块需要权限才能跑起来的东西。

### 📱 让 AI 真的动手操作手机

不是"告诉你怎么点"，是真的替你点。

- **无障碍通道**：读屏获取界面结构，按元素描述点按、滑动、输入文字，不需要坐标
- **Shizuku 通道**：拿到 ADB 级权限后可做静默安装/卸载、授权、批量操作
- **全盘文件访问**：读写 `/sdcard` 任意目录，不只是 App 沙箱
- **截图与悬浮窗**：让模型看见屏幕，也能常驻一个小窗

授权后可以说"帮我把微信里那个群的公告改一下""把这几个 App 批量卸载掉"之类的话。

### 🐧 内置 Linux 工作区

APK 里直接带着一套 Ubuntu 24.04（113 MB）。

- **PRoot 免 root 运行**，不需要刷机或解 BL
- 已预装 **Node.js 24 / npm / git**，插件宿主和脚本开箱可用
- `shell` / `fs-read` / `fs-write` / `network` 四项能力全开
- 在终端里 `apt install`、跑 Python、编译二进制都行
- 用官方的 30 MB base rootfs 也能替换（需要自己补 Node）

### 🧩 DSH 插件宿主

一个跑在 PRoot 里的 Node 24 进程，负责加载插件。

- 插件从工作区目录加载，改完重新加载即生效
- 可注入系统提示词、在输入框上方挂状态条、注册自定义面板
- 带一个插件市场索引，可按名称/作者/能力筛选

### 其余沿用上游

Material 3 Expressive 界面、多 Provider（OpenAI / Google / Anthropic 兼容）、Markdown 渲染（代码高亮 / LaTeX / 表格 / Mermaid）、联网搜索（Exa / Tavily / 智谱 / Brave 等）、MCP 与 Skills、图片与视频生成、Web 端访问、提示词变量、Provider 二维码导入导出、文件式记忆、AI 翻译、自定义请求头与请求体。

## 🧩 关于插件

插件是**可选**的。不装任何插件，APK 就是一个完整的对话客户端。

需要扩展时：

1. 进入「信息 → 插件」
2. 在输入框填入一个 `.tgz` 插件包地址
3. 点「安装插件」
4. 卸载后即时恢复默认，不需要重装 APK

**本仓库不提供任何插件包**，也不托管分发地址。需要时自行获取。

## 🏗️ 从零开始搭建

拿到 APK 之后，从空白到能用一般是这条路径：

### 第一步：配一个模型

```
设置 → 提供商 → 添加
  Base URL   https://api.example.com/v1
  API Key    sk-xxxx
  模型       gpt-4o / claude-sonnet / deepseek-chat …
```

也支持扫二维码导入别处导出的配置。

### 第二步：给权限

```
信息 → 手机能力自检
  无障碍（phone_use）  → 去开启
  全盘文件（device_file） → 去授权
  悬浮窗              → 去开启
  Shizuku（可选）      → 装了才亮
```

四项里前三个是手机操作的基础，不开就只能纯聊天。

### 第三步：初始化工作区

```
信息 → 扩展组件 → 已内置 rootfs，无需下载
信息 → 启动插件宿主
```

宿主起来后，工作区里会有一个可用的 Ubuntu 环境加 Node 运行时。

### 第四步：按需加能力

| 想要什么 | 怎么做 |
|---|---|
| 改语气、加人设 | 装一个提示词插件，或让 AI 帮你写 |
| 联网查资料 | 设置 → 搜索，填 Exa / Tavily 等任一家的 key |
| 装技能 | 工作区 `skills/` 目录放 `SKILL.md` |
| 接 MCP 服务 | 设置 → MCP，填服务地址 |
| 自己写插件 | 在工作区建目录，写 `index.js` 与 `package.json` |

### 第五步：开始用

工作区里能用 shell，手机能被点，模型能联网——接下来想让它干什么都行。

## ✨ Development

> [!IMPORTANT]
> This project does not accept pull requests (PRs).

This project is developed using [Android Studio](https://developer.android.com/studio).

Technology stack documentation:

- [Kotlin](https://kotlinlang.org/) (Development language)
- [Koin](https://insert-koin.io/) (Dependency Injection)
- [Jetpack Compose](https://developer.android.com/jetpack/compose) (UI framework)
- [DataStore](https://developer.android.com/topic/libraries/architecture/datastore) (Preference data
  storage)
- [Room](https://developer.android.com/training/data-storage/room) (Database)
- [Coil](https://coil-kt.github.io/coil/) (Image loading)
- [Material 3 Expressive](https://m3.material.io/) (UI design)
- [Navigation 3](https://developer.android.com/guide/navigation/navigation-3) (Navigation)
- [Okhttp](https://square.github.io/okhttp/) (HTTP client)
- [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) (JSON serialization)

> [!TIP]
> You need a `google-services.json` file at `app` folder to build the app.

## 📄 License

This project is licensed under the [GNU Affero General Public License v3.0](LICENSE) (AGPL-3.0).
