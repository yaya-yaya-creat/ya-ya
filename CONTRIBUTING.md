# 贡献指南

## 开发环境

- JDK 21
- Android SDK 37（compileSdk 37，minSdk 26）
- Gradle 由 wrapper 提供，无需单独安装

## 构建

```bash
# 通用调试包
./gradlew :app:assembleGithubDebug

# 发布包（产物在 dist/）
./gradlew :app:assembleGithubRelease packageYiya
```

> 首次构建需联网拉依赖；清过 `~/.gradle/caches` 后为冷构建（8–12 分钟）。

## 提交前

1. `./gradlew :app:assembleGithubRelease` 通过
2. 不提交密钥：`*.jks` / `keystore.properties` / `local.properties` / `dist/` 均已在 `.gitignore`
3. 改动集中在一个主题内，附一句"为什么这么改"

## 代码约定

- 只改必要的行，不顺手重构
- 新增依赖需在 PR 说明用途与许可
- 涉及权限、文件、网络的能力，必须写清触发条件与降级路径

## 分支与 PR

- `main` 为发布分支，功能开发走 `feat/xxx`
- PR 描述包含：现象 / 原因 / 改动点 / 验证方式
