<p align="center">
  <img src="../assets/logos/iphone-duo.png" alt="IPhoneDuo Logo" width="120" />
</p>

<h1 align="center">IPhoneDuo</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的双屏折叠空间实体展品（VR 影棚 / MR 透视）</strong>
  <br />
  0°–180° 连续柔性折叠 · 星光白与夜空色 · 双手抓取缩放、注视捏合与 MR 桌面放置
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v1.0.0/IPhoneDuo-v1.0.0-debug.apk"><img src="https://img.shields.io/badge/Download-IPhoneDuo%20v1.0.0%20APK-334155?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Mixed%20VR%20%2F%20MR-6366F1?style=for-the-badge" alt="Mixed Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**IPhoneDuo** 是一款基于 PICO Spatial SDK 6.3.4 `Mixed Stage` 打造的高精度工业设计空间展示与交互应用，在头显中 1:1 呈现双屏折叠设备的三维形态与开合手感，并可在**橡木石材 VR 旗舰展厅**与**真实环境 MR 透视（支持桌面放置）**之间实时切换。

> **非官方与版权声明**：本项目为非官方、非商业性质的 PICO Spatial SDK 空间渲染与交互学习演示工程，与 Apple Inc. 没有任何隶属、背书或合作关系。所有相关产品名称、商标及工业设计外观版权均归 Apple Inc. 所有；屏幕 UI（锁屏、主屏、壁纸）、柔光影棚展厅、程序化开合音效与空间交互代码均为本项目独立原创。

### 核心特性

- **1:1 米制尺寸与 0°–180° 连续柔性折叠**：精确建模展开（164.6 × 117.8 × 5.2 mm）与闭合（84.1 × 117.8 × 11.3 mm）形态，实时计算中缝柔性屏曲率、动态折痕粗糙度反射与内外屏在 32° 的自动交接显示。
- **双官方配色与 2K 原创显示内容**：支持「星光白」与「夜空色」实时切换，内置 `2048×1440` / `1440×2048` 连续渐变有序抖动（零色带）的原创锁屏、主屏、壁纸与息屏状态。
- **VR 旗舰影棚 ↔ MR 透视与桌面放置**：VR 模式呈现橡木墙面、石面地坪、圆形展台与三盏方向光 + 柔光箱 HDR 环境反射；切换 MR 后平滑隐去影棚显露真实环境，点击「放到桌面」按需申请空间数据权限并将 1:1 展品置于前方上向桌面并附柔和接触阴影。
- **自然 6DoF 手柄/手势交互与智能避让控制台**：支持单手抓取翻转、双手相对旋转与 `1×–3×` 拉缩放、手部捏合与注视捏合；空间控制台按佩戴视角自动避让手机三维包围盒，近距微距观赏（双摄微距 / 铰链微距）不挡视野。

## 实机画面

> 以下截屏全部采自 PICO Space Pro 的纯 VR 影棚实机验收（2560×1440 空间截屏，19/19 语义控件验证通过，0 崩溃 0 过载）。

<p align="center">
  <img src="../assets/screenshots/iphone-duo/vr-half-fold.jpg" alt="星光白 110° 悬停折叠" width="820" />
  <br />
  <sub>VR 旗舰影棚：星光白 110° 半折态（3.0× 展示）与自适应空间控制台</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/iphone-duo/vr-home.jpg" alt="180° 展平主屏" width="820" />
  <br />
  <sub>180° 展平态：2K 原创宽屏主界面与柔光箱金属边框高光</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/iphone-duo/vr-night-camera.jpg" alt="夜空色双摄与铰链微距" width="820" />
  <br />
  <sub>夜空色背面微距：磨砂背板、环形包边双摄台阶与折叠钛金属铰链</sub>
</p>

## 手柄与手势交互

| 输入方式 | 操作 | 功能 |
| --- | --- | --- |
| **单手扳机 / 握把 / 手部捏合** | 对准展品抓住并移动/旋转 | 自由拖动与 6DoF 翻转，松开后定格在空中 |
| **双手同时抓取** | 拖动中点 / 相对旋转 / 拉开或靠拢 | 平移、双轴旋转，以及在 `1×` 至 `3×` 之间平滑缩放 |
| **注视捏合（可选）** | 在控制台开启「启用注视捏合」并授权 | 注视展品后直接手部捏合抓取 |
| **抓取中推动摇杆上下** | 上推展开 / 下推合拢 | 实时微调 0°–180° 折叠角度并伴阻尼音效与震动 |
| **左手 `X` 键** | 短按 | 一键将展品复位至原尺寸与标准机位 |
| **右手 `A` 键** | 短按 | 收起或展开空间控制台，并可恢复便捷机位 |
| **空间控制台** | 射线点击 | 连续折角滑块、0°/110°/180° 预设、双摄/铰链微距、VR/MR 切换、星光白/夜空色、四套屏幕内容、放到桌面 |

## 技术架构

| 模块 | 路径 | 说明 |
| --- | --- | --- |
| 几何与交互数学 | `app/src/main/java/com/riba2534/iphoneduo/model/Exhibit.kt` | 米制尺寸、双半机身运动学、柔性屏中缝拟合、单/双手抓取缩放数学 |
| 场景与屏幕渲染 | `render/DuoScene.kt`、`render/ScreenArt.kt` | 后台解析网格与 2K 原创屏幕生成，主线程分批上传 ECS，实时更新中缝软屏网格与折痕粗糙度贴图 |
| 控制台与追踪编排 | `content/ExhibitController.kt`、`content/HomeStage.kt` | 控制台智能视锥避让、手柄/手部追踪、MR 桌面平面放置、音效与震动 |
| 离线资产转换工具 | `tools/convert_apple_model.py`、`tools/create_studio_assets.py` | OpenUSD 网格批处理转换、柔光箱 `softboxes.hdr` 环境光与合成开合音效生成 |

## 构建与安装

- **包名**：`com.riba2534.iphoneduo`
- **当前版本**：`v1.0.0`（`versionCode = 10000`）
- **环境要求**：JDK 21、Android SDK（API 35）、PICO OS 6.3+

```bash
cd IPhoneDuo
export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 运行 JVM 单元测试（12 项）
./gradlew :app:testDebugUnitTest --no-daemon

# Android Lint 检查与构建 Debug APK
./gradlew :app:lintDebug :app:assembleDebug --no-daemon

# 安装并启动到 PICO Space Pro
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 或使用 pico-cli
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.iphoneduo
```

## 版本记录与免责声明

- **v1.0.0**：首个开源打包版本，包含 VR 橡木石材旗舰展厅、MR 透视与桌面放置、连续 0°–180° 折叠与双屏联动、智能控制台避让（12/12 JVM 单测与真机 2 轮严审通过）。
- **免责声明**：本工程仅供个人学习与 PICO Spatial SDK 空间渲染技术研究使用，非 Apple 官方软件；如需商用请移除相关第三方外观网格并替换为自有 3D 模型。
