<p align="center">
  <img src="../assets/logos/crimson-loong.png" alt="CrimsonLoong Logo" width="120" />
</p>

<h1 align="center">CrimsonLoong 赤龍</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的 1:1 巨物东方玄幻 3D 沉浸剧场</strong>
  <br />
  172 米赤龍 × 150 米霜白神龙 · 90 秒 8 章节同步原声配乐 · 冰火对波与 6DoF 掌御赤龍神珠
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v1.0.0/CrimsonLoong-v1.0.0-debug.apk"><img src="https://img.shields.io/badge/Download-CrimsonLoong%20v1.0.0%20APK-DC2626?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**CrimsonLoong（赤龍）** 将东方玄幻巨龙世界以 1:1 真实巨物尺度重构于 PICO Space Pro（4160×2176，Full Stage），创意灵感源自开源 Web 体验 [Crimson Loong](https://chetaslua.github.io/crimson-loong/)。

置身张家界式孤峰峡谷、翡翠湖泊与三间「赤龍」飞瀑古建之间，你可以自由御风 6DoF 飞行，在 90 秒 8 章节（80 BPM）同步二胡/笛子/古筝/太鼓原声配乐下，仰望 172 米赤龍盘柱苏醒、烈焰长啸，并与 150 米霜白神龙在暴风雷雨中展开冰火对波；同时可用双手柄亲自引雷、蓄力龙吟、并在掌心召唤 6DoF「赤龍神珠」吸引赤龍转首注视。

### 核心特性

- **双巨龙 90Hz 动态蒙皮与 2K PBR 龙鳞**：零拷贝动态 `RawMesh` 实时驱动 172m 赤龍与 150m 霜白神龙全身脊柱与背鳍，配备 2K PBR 龙鳞法线/粗糙度贴图、内嵌零穿模熔炉/冰晶龙喉与龙脊蓄力能量流光。
- **电影级 6 层超新星冰火对波与 360° 东方仙境**：包含 3 层反旋体积吐息、多分支分叉闪电（带青紫等离子光鞘）、6 层超新星对波核、22 层水墨云雾带、3 层 UV 滚动瀑布与白浪环、105 盏合批暖金灯笼晕、154 处风动旗幡、18 只盘旋丹顶白鹤与 160 道 3D 避鼻暴风雨丝。
- **三大 6DoF 龙域神迹与全剧同步触觉**：右扳机蓄力烈焰龙吟、左扳机云巅引雷/霜雷共鸣、右握把掌御 6DoF「赤龍神珠」（触发赤龍有界转首注视与「珠焰共鸣」）；四级优先双通道 `CinemaHapticsEngine` 同步 90s 剧情节奏。
- **稳健的舒适飞行与 UI 隔离**：支持实时头显视线 6DoF 御风飞行、30° 防晕分段转向 / 平滑转向、翡翠湖底与云巅安全边界，以及双层控制台射线保护，点按暗漆描金面板绝不误触龙吟或引雷。

## 实机画面

> 以下截屏采自 PICO Space Pro（2560×1440 空间截屏，对应真机验收基线）；当前 `v1.0.0` 已进一步完成 6 层超新星对波核、分叉闪电、左崖孔洞封堵与苔藓融合、水墨云带、白鹤雨丝以及完整双手柄三神迹升级，源码已通过全部 28 项单测与 Lint 校验。

<p align="center">
  <img src="../assets/screenshots/crimson-loong/valley-panorama.jpg" alt="赤龍山谷全景" width="820" />
  <br />
  <sub>山谷全景：张家界孤峰、「赤龍」三间瀑布古建、翡翠湖面与盘柱赤龍</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/crimson-loong/dragon-closeup.jpg" alt="赤龍龙首 PBR 特写" width="820" />
  <br />
  <sub>近观龙首：2K PBR 龙鳞法线、金鬃龙须与暮色体积云海</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/crimson-loong/dual-dragon-duel.jpg" alt="双龙冰火对波" width="820" />
  <br />
  <sub>冰火对波：172m 赤龍与 150m 霜白神龙于暴风峡谷上空烈焰霜息交锋</sub>
</p>

## 手柄与空间交互

| 按键 | 左手柄 | 右手柄 |
| --- | --- | --- |
| **摇杆 X / Y** | 沿实时头显视线的 6DoF 水平御风飞行 | X：舒适水平转向（默认 **分段 30°**，可切 **平滑**）<br>Y：平滑升降高度（主轴锁定防串扰） |
| **握把（Grip）** | **御风加速**：平滑加速至 `2.35×` 并伴气流震动 | **掌御「赤龍神珠」**：在掌心召唤 6DoF 发光神珠并向前挥投至 18m 高空，吸引赤龍转首注视 |
| **扳机（Trigger）** | **引雷 / 霜雷共鸣**：暮色召天雷、暴风引冰火共鸣（UI 射线隔离） | **烈焰龙吟**：轻扣瞬发龙啸吐息，长按蓄力爆发冲击波；持珠同扣触发「**珠焰共鸣**」（UI 射线隔离） |
| **主功能键** | **X**：切换下一剧情章节（8 大场景 + 铜锣提示音） | **A**：播放 / 暂停 90 秒史诗剧场（暂停时飞行与神迹保持实时响应） |
| **次功能键** | **Y**：显示 / 隐藏暗漆描金控制台（防误退拦截） | **B**：切换 5 大舒适观影机位（防误退拦截） |
| **摇杆按压 (`L3`/`R3`)** | 重置视角与锚点 | 重置视角与锚点 |

## 技术架构

| 模块 | 路径 | 说明 |
| --- | --- | --- |
| 离线资产烘焙工具 | `tools/bake_server.py`、`tools/baker_inject.js` | 离线烘焙龙首/古建/山峰 `.cmesh`、2K PBR 贴图、15Hz 90s 全身 `.canm` 骨骼轨与 90s 立体声配乐 `crimson_score.m4a` |
| 纯 Kotlin 逻辑核 | `app/src/main/java/com/riba2534/crimsonloong/core/` | `FilmTimeline`（90s 8 章节）、`DragonChoreography`、`DragonControlInput`（锁存 120Hz 快按边沿）、`VrCameraRig`、`DragonMiracles`、`CinemaHapticsEngine`、`ProceduralWonderTextures`（17 张程序化特效贴图）、`TerrainMeshRefiner`、`AmbientWonderChoreography` |
| Spatial SDK PBR 渲染 | `app/src/main/java/com/riba2534/crimsonloong/render/` | `DynamicDragonRenderer`、`WorldSceneBuilder`、`VfxSystem`（6 层超新星核、分叉闪电、水墨云带、白鹤与雨丝） |
| 音频与空间 UI | `audio/ScoreAudio.kt`、`CrimsonController.kt`、`content/HomeStage.kt` | 90s 立体声漂移同步配乐 + 6 通道立体声 `SoundPool` 音效 + 暗漆描金低位空间控制台 |

## 构建与安装

- **包名**：`com.riba2534.crimsonloong`
- **当前版本**：`v1.0.0`（`versionCode = 10000`）
- **环境要求**：JDK 21、Android SDK（API 35）、PICO OS 6.3+

```bash
cd CrimsonLoong
export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 运行 JVM 单元测试（28 项）
./gradlew :app:testDebugUnitTest --no-daemon

# Android Lint 检查与构建 Debug APK
./gradlew :app:lintDebug :app:assembleDebug --no-daemon

# 安装并启动到 PICO Space Pro
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 或使用 pico-cli
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.crimsonloong
```

## 版本记录与致谢

- **v1.0.0**：首个开源打包版本，包含双巨龙动态蒙皮、90s 同步原声配乐、6 层超新星冰火对波、山谷仙境升维及双手柄三神迹交互（28/28 JVM 单测通过）。
- **创意灵感致谢**：世界观与双龙演出创意致敬 [chetaslua/crimson-loong](https://chetaslua.github.io/crimson-loong/)，PICO Spatial SDK 原生渲染引擎、离线修补管线、程序化特效与双手柄交互系统均为独立重构实现。
