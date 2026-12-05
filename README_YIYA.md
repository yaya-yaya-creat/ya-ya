# yi-ya

> RikkaHub 的定制版：在手机上跑一个能**真正操作手机**的 AI 客户端——低算力、可不依赖电脑。

## 和上游的差别

| 能力 | 说明 |
|---|---|
| 应用名 | yi-ya（8 个语系） |
| 手机操作 | `phone_use`：截屏 → 读元素 → 点击 / 滑动 / 输入 / 启动应用（无障碍实现） |
| 文件能力 | `device_file` 读写 /sdcard，`app_files` 管理应用私有目录 |
| 逆向分析 | 内置 Ubuntu 工作区（Node 24 + git），apktool / jadx / radare2 自行安装即用 |
| 自动化 | 多步任务编排、批量处理、定时重复执行，工作区带 shell 与 cron |
| 提示词插件 | **APK 不含任何提示词文本**；需要时在「插件」页填入插件包地址安装，卸载后即恢复默认 |
| 插件面板 | 自研沙箱渲染插件 `client.js`，支持槽位胶囊；官方网页面板已移除 |
| 体积 | 自用版 182 MB（含内置 rootfs）/ 开源版 159 MB |

## 安装

1. 从 [Releases](../../releases) 下载 `yi-ya-open-arm64-v8a.apk`（大部分手机）或 `universal`（模拟器通用）
2. 覆盖安装即可，不丢数据
3. 首次进入：设置 Provider（baseUrl / apiKey / model）
4. 需要操作手机：开启无障碍；需要读写全盘：授予「所有文件访问」

## 插件

仓库与 APK 都**不包含**任何提示词内容。个性化提示词一律以插件形式从插件市场安装：

- 进入「插件」→ 填写 `.tgz` 地址 → 安装
- 插件从 npm 拉取，装到应用私有工作区，随装随用、随时卸载
- 卸载插件后，聊天请求不再附带任何附加提示词

## 构建

```bash
JAVA_HOME=/path/to/jdk21 ./gradlew :app:assembleGithubRelease packageYiya
# 产物：dist/yi-ya-*.apk
```

签名：仓库不含密钥；本地构建请自备 `keystore.properties` 或使用 debug 签名。

## 隐私

- 对话内容只发往你配置的 Provider
- 不内置任何统计 SDK；`allowBackup=false`
- 手机操作能力全部在本机执行，不上传截图

## 许可

AGPL-3.0（继承上游 RikkaHub）。第三方组件见 [NOTICE.md](NOTICE.md)。

## 声明

本项目仅供个人学习与自用；请遵守你所在地区的法律法规与所使用服务商的条款。
