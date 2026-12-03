# 第三方组件与许可 / Third-Party Notices

本项目（yi-ya）基于开源项目 **RikkaHub** 二次开发，整体以 **AGPL-3.0** 发布（见 LICENSE）。

## 上游

| 组件 | 许可 | 说明 |
|---|---|---|
| RikkaHub | AGPL-3.0 | Android LLM 聊天客户端，本项目的上游 |
| Jetpack Compose / AndroidX / Kotlin | Apache-2.0 | Android 官方与 JetBrains 组件 |
| Koin | Apache-2.0 | 依赖注入 |
| OkHttp、kotlinx.serialization | Apache-2.0 | 网络与序列化 |
| Room | Apache-2.0 | 本地数据库 |

## 内置资源

| 资源 | 许可 | 用途 |
|---|---|---|
| Google Sans Flex | SIL Open Font License 1.1 | 界面字体（`app/src/main/res/font`） |
| JetBrains Mono | SIL OFL 1.1 | 等宽字体 |
| 桌宠图集（`assets/pets`） | 见原仓库说明 | 桌面宠物动画 |
| KaTeX 字体与脚本 | MIT | 数学公式渲染 |
| DSH 官方前端 dist（已移除） | MIT | 曾用于实验性网页面板，当前精简包不再包含 |

## 内置 rootfs

`assets/rootfs/rootfs-arm64.tgz`（约 113 MB）是 **Ubuntu 24.04.3 LTS (Noble) arm64** 的用户态文件系统，
用于在设备上提供 PRoot 沙箱内的 Linux 终端。Ubuntu 允许再分发，本项目：

- 未修改发行版标识与版本信息
- 保留 rootfs 内各软件包的原始版权文件（`/usr/share/doc/*/copyright`）
- **与 Canonical Ltd. 无任何隶属、赞助或背书关系**，「Ubuntu」为其商标

若不需要该能力，可直接删除此目录，App 会自动降级为「未内置 rootfs」，聊天与手机操作不受影响。

## 插件

本仓库**不包含任何插件包**。插件（含提示词内容）由用户自行指定地址安装，
各自遵循其原始许可，不在本仓库分发。

## 已移除的第三方素材

为规避来源不明的素材，以下内容已从仓库删除：

| 内容 | 位置 | 原因 |
|---|---|---|
| 第三方角色立绘 | `res/drawable-nodpi/avatar_default_fujiang.png` | 角色形象版权不明；默认头像改用应用自身图标 |
| 两个音效片段 | `res/raw/bingbingbing.mp3`、`res/raw/gangguan.mp3` | 来源不可考；相关设置项已置空 |

## 联系方式

如认为本仓库内容侵犯权益，请提 Issue，我们会核实并移除。
