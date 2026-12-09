<p align="center">
  <img src="assets/logos/pico-apps-logo.png" alt="pico-apps Logo" width="140" />
</p>

<h1 align="center">pico-apps</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的开源空间计算与全沉浸 3D 应用合集</strong>
  <br />
  一项目一目录，各自独立维护源码与文档；每个版本的完整编译产物均在 GitHub Releases 打包发布，下载即可装机体验。
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases"><img src="https://img.shields.io/github/v/release/riba2534/pico-apps?style=for-the-badge&color=0EA5E9" alt="Latest Release" /></a>
  <img src="https://img.shields.io/badge/PICO_OS-6.3%2B-00A8E8?style=for-the-badge" alt="PICO OS 6.3+" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-6366F1?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <img src="https://img.shields.io/badge/Kotlin-2.1-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 2.1" />
  <a href="https://github.com/riba2534/pico-apps/stargazers"><img src="https://img.shields.io/github/stars/riba2534/pico-apps?style=for-the-badge&color=f5a623" alt="GitHub Stars" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-0F766E?style=for-the-badge" alt="MIT License" /></a>
</p>

<p align="center">
  <a href="#pico-apps-是什么">介绍</a> ·
  <a href="#应用一览">应用一览</a> ·
  <a href="#实机画面">实机画面</a> ·
  <a href="#快速安装到-pico-头显">快速安装</a> ·
  <a href="#从源码构建">源码构建</a> ·
  <a href="#仓库结构与版本发布">版本发布</a> ·
  <a href="#致谢版权与免责声明">致谢与声明</a>
</p>

---

## pico-apps 是什么

**pico-apps** 集中管理面向 **PICO Space Pro（4160×2176，PICO OS 6.3+）** 开发的一系列开源空间应用，全部基于 **PICO Spatial SDK 6.3.4 + Kotlin + Compose SpatialUI / ECS** 构建。

这里不只是把网页塞进平面窗口，而是重点探索头显原生 6DoF 全沉浸空间渲染、自定义 GLSL ShaderGraph、2K PBR 动态蒙皮、程序化厚涂油画与空间音频、VR/MR 混合透视以及舒适防眩晕双手柄交互：

- **统一单仓，各自独立**：每个应用占据独立顶层目录，自带完整 Gradle 工程、JVM 单元测试、离线资产生成脚本与独立 `README.md`，不互相耦合。
- **开箱即装**：每次版本发布都在 [GitHub Releases](https://github.com/riba2534/pico-apps/releases) 提供从对应提交源码直接编译的 APK 与 `SHA256SUMS.txt` 校验文件，无需搭建环境即可安装到头显。
- **可复现构建**：每个工程的核心物理、交互与数学逻辑均抽离为纯 Kotlin JVM 模块（共 105 项单元测试全通过），配置好 JDK 21 与 Android SDK 即可一条命令完成测试与打包。

## 应用一览

| 图标 | 应用 | 形态与沉浸亮点 | 版本 | 包名 | 下载 |
| :---: | --- | --- | :---: | --- | :---: |
| <img src="assets/logos/abyssal-garden.png" width="44" alt="AbyssalGarden" /> | **[AbyssalGarden 深海花园](AbyssalGarden/README.md)** | **Full Stage · 8 套自定义 GLSL ShaderGraph**<br />28m 发光幽灵巨鲸、热液喷口、古沉船、38 只水母、1,440 条鱼群、6DoF 探灯与生物声呐共鸣、24 kHz 水下空间声景 | `v1.0.0` | `com.riba2534.abyssalgarden` | [APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/AbyssalGarden-v1.0.0-debug.apk) |
| <img src="assets/logos/crimson-loong.png" width="44" alt="CrimsonLoong" /> | **[CrimsonLoong 赤龍](CrimsonLoong/README.md)** | **Full Stage · 1:1 巨物东方玄幻剧场**<br />172m 赤龍与 150m 霜白神龙动态蒙皮、2K PBR 龙鳞、90s 同步原声配乐、6 层超新星冰火对波、掌御 6DoF 赤龍神珠与引雷 | `v1.0.0` | `com.riba2534.crimsonloong` | [APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/CrimsonLoong-v1.0.0-debug.apk) |
| <img src="assets/logos/oil-paint-3d.png" width="44" alt="OilPaint3D" /> | **[OilPaint3D 立体油画世界](OilPaint3D/README.md)** | **Full Stage · 3D 程序化厚涂油画**<br />极光雪原（可步入北欧壁炉画室与呼吸橘猫）+ 秋日森林（清溪木桥、飞鸟与丁达尔光柱）、空中 3D 挥笔与方位空间声景 | `v1.0.0` | `com.riba2534.oilpaint3d` | [APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/OilPaint3D-v1.0.0-debug.apk) |
| <img src="assets/logos/iphone-duo.png" width="44" alt="IPhoneDuo" /> | **[IPhoneDuo](IPhoneDuo/README.md)** | **Mixed Stage · VR 旗舰影棚 ↔ MR 透视**<br />双屏 0°–180° 连续柔性折叠、星光白 / 夜空色、2K 原创屏显、双手抓取缩放、注视捏合与 MR 桌面放置 | `v1.0.0` | `com.riba2534.iphoneduo` | [APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/IPhoneDuo-v1.0.0-debug.apk) |
| <img src="assets/logos/star-drift.png" width="44" alt="StarDrift" /> | **[StarDrift 星轨漂移](StarDrift/README.md)** | **Full Stage · 原创 3D 星际霓虹卡丁车**<br />全程序化霓虹赛道与 13 路合成音效、3 圈 AI 竞速、三档漂移集气小喷、追尾 / 沙盘双视角与双手方向盘体感模式 | `v1.0.0` | `com.riba2534.stardrift` | [APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/StarDrift-v1.0.0-debug.apk) |
| <img src="assets/logos/hello-pico.png" width="44" alt="HelloPico" /> | **[HelloPico](HelloPico/README.md)** | **Planar Window · 极简空间入门模板**<br />基于官方 Planar 模板构建的最小 SpatialUI 平面窗口与交互计数器，用于开发环境与真机链路冒烟验证 | `v1.0.0` | `com.riba2534.hellopico` | [APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/HelloPico-v1.0.0-debug.apk) |

> 完整安装包列表与 SHA-256 校验文件请前往 [Release v1.0.0](https://github.com/riba2534/pico-apps/releases/tag/v1.0.0)。点击每个应用的名称可查看详细的手柄键位表、实机画廊与架构说明。

## 实机画面

以下画面均采自 PICO Space Pro（2560×1440 空间实机截屏，压缩为 1280px 宽展示）。其中 `AbyssalGarden`、`CrimsonLoong`、`OilPaint3D` 展示的是前一轮真机验收基线截图，当前 `v1.0.0` 在此基础上又完成了最新一轮画面细节升维与双手柄交互重构。

<p align="center">
  <img src="assets/screenshots/abyssal-garden/whale-sanctuary.jpg" alt="AbyssalGarden 鲸尾圣殿" width="880" />
  <br />
  <sub><strong>AbyssalGarden 深海花园</strong> — 鲸尾圣殿、发光水母与巨型海带林</sub>
</p>

<p align="center">
  <img src="assets/screenshots/crimson-loong/valley-panorama.jpg" alt="CrimsonLoong 赤龍山谷全景" width="880" />
  <br />
  <sub><strong>CrimsonLoong 赤龍</strong> — 张家界孤峰、「赤龍」三间瀑布古建与 172 米盘柱赤龍</sub>
</p>

<p align="center">
  <img src="assets/screenshots/oil-paint-3d/aurora-ridge.jpg" alt="OilPaint3D 极光雪原" width="880" />
  <br />
  <sub><strong>OilPaint3D 立体油画世界</strong> — Aurora 极光雪原，手提暖灯漫步立体厚涂名画</sub>
</p>

<p align="center">
  <img src="assets/screenshots/oil-paint-3d/autumn-trail.jpg" alt="OilPaint3D 秋日森林" width="880" />
  <br />
  <sub><strong>OilPaint3D 立体油画世界</strong> — Autumn wood 秋日森林，厚涂落叶、走廊晨雾与林隙光柱</sub>
</p>

<p align="center">
  <img src="assets/screenshots/iphone-duo/vr-half-fold.jpg" alt="IPhoneDuo VR 影棚展厅" width="880" />
  <br />
  <sub><strong>IPhoneDuo</strong> — VR 旗舰影棚中的星光白 110° 悬停折叠与自适应空间控制台</sub>
</p>

<p align="center">
  <img src="assets/screenshots/star-drift/track-preview.jpg" alt="StarDrift 星轨漂移" width="880" />
  <br />
  <sub><strong>StarDrift 星轨漂移</strong> — 全程序化星际极光霓虹赛道</sub>
</p>

## 快速安装到 PICO 头显

### 1. 从 GitHub Releases 下载 APK

打开 [最新 Release 页面](https://github.com/riba2534/pico-apps/releases/latest) 下载你想体验的应用 APK（以及可选的 `SHA256SUMS.txt` 校验文件）：

```bash
# 下载后校验完整性（macOS / Linux）
shasum -a 256 -c SHA256SUMS.txt --ignore-missing
# 或在 Linux 上使用：
sha256sum -c --ignore-missing SHA256SUMS.txt
```

### 2. 通过 USB 安装到 PICO Space Pro

确保头显已开启开发者模式并通过 USB 连接电脑，以下两种方式任选其一：

```bash
# 方式 A：使用 adb 直接安装
adb devices
adb install -r AbyssalGarden-v1.0.0-debug.apk

# 方式 B：使用 PICO 官方 pico-cli 安装并启动
pico-cli device list
pico-cli app install AbyssalGarden-v1.0.0-debug.apk
pico-cli app launch com.riba2534.abyssalgarden
```

## 从源码构建

### 环境要求

| 工具 | 要求 | 说明 |
| --- | --- | --- |
| **JDK** | JDK 21 | 可使用本机 JDK 21 或 `pico-cli` 安装的便携 JDK 21 |
| **Android SDK** | Platform API 35 (`compileSdk = 35`, `minSdk = 35`) | 通过环境变量 `ANDROID_HOME` 指定，或在子项目下放置 `local.properties` |
| **PICO Spatial SDK** | `6.3.4`（BOM） | 已在各子项目 `settings.gradle.kts` 配置 Volcengine Maven 仓库，Gradle 自动拉取 |
| **目标架构** | `arm64-v8a` | 面向 PICO Space Pro（PICO OS 6.3+）及 PICO Emulator |

### 构建单个应用

```bash
git clone https://github.com/riba2534/pico-apps.git
cd pico-apps

export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 进入任意应用目录运行单元测试、Lint 与构建
cd AbyssalGarden
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
```

编译产物位于 `<AppName>/app/build/outputs/apk/debug/app-debug.apk`。如果不希望配置全局 `ANDROID_HOME`，也可以在对应应用目录下新建未跟踪的 `local.properties`（已被 `.gitignore` 忽略）：

```properties
sdk.dir=/path/to/Android/sdk
```

## 仓库结构与版本发布

```text
pico-apps/
├── README.md                 # 仓库总览与安装构建指南
├── LICENSE                   # MIT 开源协议
├── assets/
│   ├── logos/                # 仓库主 Logo 与 6 款应用专属图标
│   └── screenshots/          # PICO Space Pro 实机空间截屏（已做清晰度与体积平衡）
├── scripts/
│   └── release.sh            # 一键测试、构建、校验并发布 GitHub Release 的脚本
├── AbyssalGarden/            # 深海花园（README + 源码 + C++/Shader 工具）
├── CrimsonLoong/             # 赤龍（README + 源码 + 离线资产烘焙工具）
├── OilPaint3D/               # 立体油画世界（README + 源码 + 音频合成脚本）
├── IPhoneDuo/                # 双屏折叠空间展品（README + 源码 + USD 转换工具）
├── StarDrift/                # 星轨漂移（README + 源码 + 音频合成脚本）
└── HelloPico/                # PICO Spatial SDK Planar 极简入门工程
```

### 版本发布规范与自动化脚本

本仓库同时支持**合集里程碑发版**与**单应用独立迭代发版**，所有编译产物与 `SHA256SUMS.txt` 统一通过 `scripts/release.sh` 发布到 GitHub Releases：

| 发版模式 | Tag 规范 | 产物命名 | 命令示例 |
| --- | --- | --- | --- |
| **全套合集里程碑** | `vX.Y.Z`（标记为 Latest） | `<AppName>-vX.Y.Z-debug.apk` × 6 + `SHA256SUMS.txt` | `./scripts/release.sh --all v1.0.0` |
| **单应用独立迭代** | `<app-slug>-vX.Y.Z` | `<AppName>-vX.Y.Z-debug.apk` + `SHA256SUMS.txt` | `./scripts/release.sh --app AbyssalGarden v1.1.0` |

支持 `--dry-run` 仅在本地 `dist/<tag>/` 完成测试、构建与 SHA-256 打包验证而不推送远端，支持 `--notes-file <path>` 传入自定义发布说明。

## 致谢、版权与免责声明

- **开源创意与视觉灵感致谢**：
  - `AbyssalGarden` 的深海生物发光世界概念受 [noniv/abyssal-garden](https://noniv.github.io/abyssal-garden/) 启发；
  - `CrimsonLoong` 的东方双龙与孤峰仙境创意致敬 [chetaslua/crimson-loong](https://chetaslua.github.io/crimson-loong/)；
  - `OilPaint3D` 的立体厚涂油画与极光/秋林双主题概念致敬开源 Web 作品 **Oil paint**。
  上述应用的 PICO Spatial SDK 6.3.4 原生引擎、Kotlin/GLSL 实现、程序化材质声景与 6DoF 手柄交互均为独立开发重构。
- **`IPhoneDuo` 非官方免责声明**：
  - `IPhoneDuo` 为非官方、非商业性质的 PICO Spatial SDK 空间渲染与折叠交互学习演示项目，与 Apple Inc. 没有任何关联或背书。相关产品名称、商标及工业设计外观版权均归 Apple Inc. 所有。
- **开源协议**：本仓库自研代码按 [MIT License](LICENSE) 开源。
