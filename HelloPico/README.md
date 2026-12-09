<p align="center">
  <img src="../assets/logos/hello-pico.png" alt="HelloPico Logo" width="120" />
</p>

<h1 align="center">HelloPico</h1>

<p align="center">
  <strong>PICO Spatial SDK 6.3.4 极简平面窗口（Planar）入门与链路验证工程</strong>
  <br />
  最小可运行 Kotlin + SpatialUI 模板，用于验证构建、签名、安装与真机交互全链路
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v1.0.0/HelloPico-v1.0.0-debug.apk"><img src="https://img.shields.io/badge/Download-HelloPico%20v1.0.0%20APK-0284C7?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Container-Planar%20Window-0EA5E9?style=for-the-badge" alt="Planar Window" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**HelloPico** 是整个 `pico-apps` 仓库的最小入门与开发环境冒烟工程，基于 `pico-cli project create --sdk-type spatial --template planar` 搭建。

应用启动后在 PICO Space Pro 空间中打开一块平面窗口（Planar `DefaultWindowContainer`），使用官方 SpatialUI（`PicoTheme`、`Text`、`Button`）展示「你好，PICO」标题与交互点击计数器。除 `HomePage.kt` 外均保持官方模板原样，便于新手快速对照学习或排查本地 JDK 21 / Android SDK / `pico-cli` 链路问题。

### 核心特性

- **零额外依赖的官方 Planar 模板**：完整保留 `SpatialApplication` → `LaunchActivity` → `Main.kt` → `HomePage.kt` 最小骨架。
- **标准 SpatialUI 规范示例**：全程使用 `com.pico.spatial.ui.design` 组件与 `PicoTheme.colorScheme` / `PicoTheme.typography`，不混用 Android Material 组件。
- **快速冒烟验证**：几十秒内完成单测、Lint 与 APK 打包，适合首次配置 PICO Space Pro 开发环境时第一时间跑通真机/模拟器。

## 空间交互

| 操作 | 效果 |
| --- | --- |
| **手柄射线 / 手部捏合点击「点我试试」按钮** | 实时累加点击计数并刷新按钮文案（使用 `rememberSaveable` 保持状态） |
| **拖拽窗口底部栏** | 按 PICO OS 原生 Planar 窗口交互在空间中自由移动与摆放 |

## 目录结构

| 文件 | 说明 |
| --- | --- |
| `app/src/main/java/com/riba2534/hellopico/platform/SpatialApplication.kt` | `Application` 入口，调用 `launch(::mainApp)` 启动空间应用 |
| `app/src/main/java/com/riba2534/hellopico/platform/LaunchActivity.kt` | 继承 `SpatialLaunchActivity` 的启动 Activity |
| `app/src/main/java/com/riba2534/hellopico/Main.kt` | 创建 `DefaultWindowContainer` 并包裹 `PicoTheme` |
| `app/src/main/java/com/riba2534/hellopico/content/HomePage.kt` | 空间平面窗口的 Compose UI 与点击计数逻辑 |
| `app/src/main/AndroidManifest.xml` | 声明 Planar 窗口形态（`1 = Planar`）与默认窗口尺寸 meta-data |

## 构建与安装

- **包名**：`com.riba2534.hellopico`
- **当前版本**：`v1.0.0`（`versionCode = 10000`）
- **环境要求**：JDK 21、Android SDK（API 35）、PICO OS 6.3+

```bash
cd HelloPico
export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 运行 JVM 单元测试与 Lint 检查
./gradlew :app:testDebugUnitTest :app:lintDebug --no-daemon

# 构建 Debug APK
./gradlew :app:assembleDebug --no-daemon

# 安装并启动到 PICO Space Pro 或 PICO Emulator
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 或使用 pico-cli
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.hellopico
```

## 版本记录

- **v1.0.0**：首个开源打包版本，完成 PICO Space Pro 真机启动、空间语义控件查询与点击计数验证（1/1 JVM 单测通过）。
