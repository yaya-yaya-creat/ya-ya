<div align="center">

<img src="docs/icon.png" alt="yi-ya" width="120" />

# yi-ya

**让 AI 真正动手操作你的手机**

RikkaHub 非官方定制分支 · Android AI 智能体 · 自动化 · 逆向分析

[![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#-让-ai-真的动手操作手机)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](#-development)
[![License](https://img.shields.io/badge/License-AGPL--3.0-blue)](#-license)
[![Download](https://img.shields.io/badge/Download-Releases-2ea44f)](../../releases)

</div>

> **本项目是 [RikkaHub](https://github.com/rikkahub/rikkahub) 的非官方定制分支（yi-ya）。**
> 与上游作者无隶属关系，也未获其背书。许可证 AGPL-3.0。
>
> 开源版**不包含任何提示词内容**，个性化提示词以插件形式自行安装。

---

## 🚀 下载

本项目不发布到应用商店，也没有独立官网。APK 只在 GitHub Releases 提供：

🔗 **[Releases](../../releases)**

> [!WARNING]
> 本仓库是 RikkaHub 的非官方分支，与上游作者无隶属关系。
> 分支问题不要报到上游；上游的问题也不代表本分支。

---

## ✨ 能力一览

| 模块 | 能力 | 依赖 |
|---|---|---|
| 📱 手机操作 | 读屏 → 点按 / 滑动 / 输入 / 启动应用 | 无障碍 |
| 📱 手机操作 | 静默安装、卸载、授权、批量操作 | Shizuku（可选） |
| 📂 文件系统 | 读写 `/sdcard` 任意目录、应用私有目录 | 所有文件访问 |
| 🐧 Linux 工作区 | Ubuntu 24.04 + Node 24 + git，免 root 运行 | 内置 rootfs |
| 🔍 逆向分析 | APK 解包、反编译、脚本分析、抓包辅助 | Linux 工作区 |
| ⚙️ 自动化 | 多步任务编排、批量处理、定时重复执行 | 上述能力组合 |
| 🧩 插件宿主 | 加载插件、注入提示词、自定义面板 | rootfs |

---

## 📱 让 AI 真的动手操作手机

不是「告诉你怎么点」，是真的替你点。

- **无障碍通道**：读屏获取界面结构，按元素描述点按、滑动、输入文字，不需要坐标
- **Shizuku 通道**：拿到 ADB 级权限后可做静默安装/卸载、授权、批量操作
- **全盘文件访问**：读写 `/sdcard` 任意目录，不只是 App 沙箱
- **截图与悬浮窗**：让模型看见屏幕，也能常驻一个小窗

授权后可以说「帮我把微信里那个群的公告改一下」「把这几个 App 批量卸载掉」之类的话。

---

## 🐧 内置 Linux 工作区

APK 里直接带着一套 Ubuntu 24.04（113 MB）。

- **PRoot 免 root 运行**，不需要刷机或解 BL
- 已预装 **Node.js 24 / npm / git**，插件宿主和脚本开箱可用
- `shell` / `fs-read` / `fs-write` / `network` 四项能力全开
- 在终端里 `apt install`、跑 Python、编译二进制都行
- 用官方的 30 MB base rootfs 也能替换（需要自己补 Node）

---

## 🔍 逆向分析

工作区是一个完整的 Ubuntu，逆向工具链不用另配机器，装完就能跑：

```bash
# APK 结构与资源
apt install -y apktool
apktool d target.apk -o out

# dex → Java 源码
pip install jadx
jadx -d out target.apk

# so / 二进制
apt install -y binutils radare2
r2 -A libfoo.so
objdump -d libfoo.so | head
```

实际能干的活：

- 拆包看 `AndroidManifest.xml`、权限、组件导出面
- 反编译 dex，定位校验逻辑、网络请求、加密实现
- 对比两个版本的差异，看谁改了什么
- 配合抓包（工作区里跑 mitmproxy / 手机走代理）还原接口协议
- 跑 Python 脚本做批量处理：签名校验、资源提取、字符串扫描

> 工具链自己 `apt install` / `pip install`，不进 APK、不占安装体积。

---

## ⚙️ 自动化

单个动作是「点一下」，串起来才是自动化：

| 场景 | 怎么跑 |
|---|---|
| 批量清理 | 「把这几个 App 卸载掉，保留数据目录」 |
| 重复打卡 | 「每天早上 8 点打开某 App 签到，失败重试三次」 |
| 数据搬运 | 「把这个目录的图片按日期归档，压缩后传网盘」 |
| 界面回归 | 「把这个页面每个按钮点一遍，记录报错」 |
| 跨 App 流程 | 「从聊天记录提取地址，填进外卖 App 下单页」 |

工作区里有 shell 和 cron，长时间任务不用一直开着对话。

---

## 🧩 DSH 插件宿主

一个跑在 PRoot 里的 Node 24 进程，负责加载插件。

- 插件从工作区目录加载，改完重新加载即生效
- 可注入系统提示词、在输入框上方挂状态条、注册自定义面板
- 带一个插件市场索引，可按名称/作者/能力筛选

### 关于插件

插件是**可选**的。不装任何插件，APK 就是一个完整的对话客户端。

需要扩展时：

1. 进入「信息 → 插件」
2. 在输入框填入一个 `.tgz` 插件包地址
3. 点「安装插件」
4. 卸载后即时恢复默认，不需要重装 APK

**本仓库不提供任何插件包**，也不托管分发地址。需要时自行获取。

> [!IMPORTANT]
> **插件兼容性说明**
>
> 插件市场与插件面板按 DSH 的架构设计，而本项目的工作区、宿主与权限模型与 DSH 存在差异，
> 因此**部分插件功能无法正常使用**，插件面板同样如此。
>
> 本项目的取舍是：与其保证每个插件开箱即跑，不如把权限和能力给足——无障碍、全盘文件、
> 内置 Ubuntu、shell、网络全开，AI 可以在工作区里直接读插件源码、改适配层、重新加载，
> 把跑不起来的插件修到能用。
>
> - 插件**逻辑**通常可以被 AI 修好，实际功能有机会正常使用
> - **原生面板的渲染无法保证**：依赖 DSH 特定运行时与 UI 契约的部分，可能显示不全或直接空白

### 其余沿用上游

Material 3 Expressive 界面、多 Provider（OpenAI / Google / Anthropic 兼容）、Markdown 渲染（代码高亮 / LaTeX / 表格 / Mermaid）、联网搜索（Exa / Tavily / 智谱 / Brave 等）、MCP 与 Skills、图片与视频生成、Web 端访问、提示词变量、Provider 二维码导入导出、文件式记忆、AI 翻译、自定义请求头与请求体。

---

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

---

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

---

## 📄 License

This project is licensed under the [GNU Affero General Public License v3.0](LICENSE) (AGPL-3.0).
