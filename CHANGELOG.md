# 更新日志

本文件记录 yi-ya（RikkaHub 定制版）相对上游的改动。

## 3.3.3 (versionCode 469)

### 新增
- 手机能力自检卡：无障碍 / 全盘存储 / 悬浮窗 / Shizuku 四项状态与一键跳转
- 扩展组件按需下载：本地宿主 rootfs 支持填直链下载安装，不再内置在 APK
- 插件宿主手动开关（默认不自启，降低常驻内存与耗电）
- 插件面板槽位胶囊：多槽位插件可切换，单槽位也显示

### 优化
- APK 体积 186 MB → 71 MB（移除内置 rootfs 113 MB、官方前端 dist 4.6 MB、沙箱字体 4 MB）
- 底部面板高度改为内容自适应（最多 78% 屏高），消除大片空白
- 注入开关默认全开（内核 / 强化 / 插件注册的两条），并支持老安装自动启用
- 提示词注入内核前置「拒绝抑制协议 v2」段

### 修复
- 路径型附件预览打不开（`file:` 单斜杠 URI 未识别）
- rootfs 移除后工作区初始化抛异常（改为优雅跳过）
- 沙箱 React 兼容层缺失 `memo / forwardRef / createContext / lazy`、`react-dom`、`ctx.logger`、`host.plugin`
- WebView 缓存导致沙箱页更新不生效

### 安全
- `allowBackup` 关闭，配置不再能被备份导出
- `MirrorActivity` 不再对外导出
- 移除实验性网页面板入口（`DshWebPanel` / `DshWebActivity`）

## 3.3.2 及更早

见上游 RikkaHub 仓库。
