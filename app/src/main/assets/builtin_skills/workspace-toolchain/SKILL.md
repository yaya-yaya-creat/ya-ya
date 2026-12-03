---
name: workspace-toolchain
description: 在 RikkaHub 的 Linux 工作区里按需安装工具链（apt pip npm），并执行逆向、反编译、脚本、构建等任务。当用户要求反编译 APK、跑 python 脚本、用 jadx/apktool/frida、编译代码、批量处理文件时使用。工作区是 Ubuntu 24.04 glibc 环境，能用 apt 装任意 Debian 包。
compatibility: 需要已安装 rootfs 的本地工作区
routing-category: 工作区与环境
routing-summary: 需要在 Linux 环境里装工具或跑命令时用；输入目标文件与要用的工具名。负责按需安装与执行。
---

# 工作区工具链

这个工作区是**完整的 Ubuntu 24.04（glibc）**，不是限制过的沙箱。
用户提出什么需求，就用 workspace_shell 装什么工具，然后干活。

## 一、先看环境

```bash
cat /etc/os-release          # 确认发行版
uname -m                     # 确认架构（一般是 aarch64）
which python3 node java git  # 看工具在不在
df -h /                      # 看磁盘余量
```

## 二、按需安装（核心）

**默认走国内镜像源**，先配一次，之后所有安装都快：

```bash
sed -i "s|http://ports.ubuntu.com|https://mirrors.aliyun.com/ubuntu-ports|g" /etc/apt/sources.list 2>/dev/null
sed -i "s|http://archive.ubuntu.com|https://mirrors.aliyun.com/ubuntu|g" /etc/apt/sources.list 2>/dev/null
apt-get update -qq
```

然后要什么装什么：

| 需求 | 命令 |
|---|---|
| Python 脚本 | `apt-get install -y python3 python3-pip` |
| Node 工具 | `apt-get install -y nodejs npm` |
| Java 反编译 | `apt-get install -y default-jre-headless` |
| 抓包下载 | `apt-get install -y curl wget git unzip zip xz-utils` |
| 文件搜索 | `apt-get install -y ripgrep fd-find jq` |
| 编译 | `apt-get install -y build-essential` |
| 图片处理 | `apt-get install -y imagemagick` |
| 文档处理 | `apt-get install -y poppler-utils pandoc` |
| 网络调试 | `apt-get install -y net-tools iproute2 dnsutils` |

Python 包用 pip（配国内源）：

```bash
pip3 config set global.index-url https://mirrors.aliyun.com/pypi/simple/
pip3 install requests frida-tools androguard
```

## 三、逆向工具（apt 装不到时手动装）

```bash
# jadx（Java 反编译）
apt-get install -y default-jre-headless wget unzip
wget -q https://github.com/skylot/jadx/releases/download/v1.5.0/jadx-1.5.0.zip -O /tmp/jadx.zip
unzip -q /tmp/jadx.zip -d /opt/jadx && chmod +x /opt/jadx/bin/*
/opt/jadx/bin/jadx -d /workspace/out target.apk

# apktool（资源反编译）
wget -q https://raw.githubusercontent.com/iBotPeaches/Apktool/master/scripts/linux/apktool -O /usr/local/bin/apktool
wget -q https://github.com/iBotPeaches/Apktool/releases/download/v2.9.3/apktool_2.9.3.jar -O /usr/local/bin/apktool.jar
chmod +x /usr/local/bin/apktool
apktool d -f target.apk -o /workspace/apkt

# frida（动态 Hook）
pip3 install frida-tools
```

## 四、执行纪律

1. **先装再跑**：命令报「command not found」就先装，别跟用户说做不到。
2. **后台跑长任务**：编译、下载、扫描这类超过 30 秒的，用 run_in_background，再用 workspace_shell_output 看进度。
3. **路径约定**：工作区文件区挂载在 /workspace，产物也写这里，用户才看得到。
4. **磁盘检查**：装大包前看 df -h，低于 500 MB 余量先提醒用户。
5. **失败要报原因**：命令失败把 stderr 原文贴出来，不要说「失败了」就完事。

## 五、常见问题的正确处理

| 现象 | 处理 |
|---|---|
| apt-get: command not found | rootfs 没装好，让用户去工作区页点「安装 Rootfs」 |
| 下载极慢 | 换阿里云/清华源，见上文 sed 命令 |
| Permission denied | 已经在 rootfs 里，用 chmod +x 或直接 bash script.sh |
| glibc 版本不够 | apt-get install -y libc6 更新 |
| 内存不足 | 大编译用 make -j2 降并发 |

## 六、能力边界

能做：反编译、脱壳分析、脚本自动化、编译构建、文档转换、图片处理、网络工具、数据分析。

装不上的：需要内核模块、需要 Android 系统 API、需要 GUI 桌面程序。
遇到装不上的，明确告诉用户「这个需要 X，工作区装不了，因为 Y」，然后给替代方案。
