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

## ✨ Features

- 🎨 Material 3 Expressive design
- 📦 Workspace: a proot-based Linux agent environment
- 📱 Phone Use: let the AI operate your phone
- 🎬 Media generation (image and video)
- 🔄 Multiple AI Provider Support: custom API / URL / models (all OpenAI, Google, Anthropic compatible api)
- 🖥️ Web access for multi-platform use
- 🛠️ MCP and Skills support
- 📝 Markdown Rendering (with code highlighting, Latex formulas, tables, Mermaid)
- 🔍 Search capabilities (Exa, Tavily, Zhipu, LinkUp, Brave, Perplexity, etc.)
- 🧩 Prompt variables (model name, time, etc.)
- 🤳 QR code export and import for providers
- 🤖 Agent customization
- 🧠 File-based memory
- 📝 AI Translation
- 🌐 Custom HTTP request headers and request bodies
- 💌 Silly Tavern character card import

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
