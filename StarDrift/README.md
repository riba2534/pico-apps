<p align="center">
  <img src="../assets/logos/star-drift.png" alt="StarDrift Logo" width="120" />
</p>

<h1 align="center">StarDrift 星轨漂移</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的全程序化原创 3D 星际霓虹卡丁车竞速游戏</strong>
  <br />
  漂移三档集气小喷 · 氮气加速 · 追尾/沙盘双视角 · 双摇杆与虚拟方向盘体感操控
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v1.0.0/StarDrift-v1.0.0-debug.apk"><img src="https://img.shields.io/badge/Download-StarDrift%20v1.0.0%20APK-9333EA?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**StarDrift（星轨漂移）** 是一款完全原创、全程序化生成的 PICO Space Pro 全沉浸 3D 卡丁车竞速游戏（Full Stage）。从星际极光霓虹赛道、4 辆悬浮赛车、星空行星背景到 13 个引擎/漂移/背景配乐音频，全部由代码生成，不依赖任何外部美术或音视频商业素材。

标题界面中，整条赛道化作缓慢自转的桌面全息沙盘悬浮于面前；开赛后切入水平锁定的防眩晕追尾视角，与 3 名 AI 车手展开 3 圈竞速，通过入弯漂移三档集气、松握把小喷、收集氮气与冲过赛道加速带争夺第一。

### 核心特性

- **完整漂移集气竞速循环**：3 圈正赛（玩家 + 3 辆 AI 车）、倒计时发车、圈速与最佳圈统计、漂移按住时长分三档集气（松开触发不同持续时间的小喷射）、氮气槽充能（最多存 2 瓶）、4 处加速带、护栏擦碰与车体碰撞。
- **双操控模式 + 追尾/沙盘双视角**：支持左右任一摇杆横推转向（取推幅更大一侧），也可按 `Y` 键切换**双手体感方向盘模式**（按双手手柄连线倾角实时计算转向）；按 `B` 键随时在追尾竞速视角与全景沙盘俯瞰视角间切换。
- **低 DrawCall 程序化渲染与异步分帧加载**：全场景约 22 个合并网格、4.4 万顶点、~25 DrawCall，纹理与网格在 `Dispatchers.Default` 后台生成并主线程分步创建 SDK 资源，避免加载期卡顿。
- **程序化音频与差异化触觉震动**：`tools/gen_audio.py` 合成 13 个音频（随车速变调的引擎声、漂移摩擦声、集气升档、氮气、倒计时、背景乐），配合集气升档、喷射、撞墙及漂移单侧持续轻震反馈。

## 实机画面

<p align="center">
  <img src="../assets/screenshots/star-drift/track-preview.jpg" alt="星轨漂移霓虹赛道与星空" width="820" />
  <br />
  <sub>星轨漂移：霓虹星际赛道、极光光带与悬浮星空穹顶</sub>
</p>

## 手柄与空间交互

| 按键 | 功能 | 说明 |
| --- | --- | --- |
| **右扳机 / 左扳机** | 油门 / 刹车与倒车 | 线性模拟油门与制动 |
| **左摇杆 / 右摇杆 左右** | 转向 | 任一摇杆横推均可转向，推幅更大一侧生效 |
| **右摇杆 上下** | 调节追尾镜头远近 | 在追尾模式下动态调节世界缩放（`0.2–1.0`） |
| **左 / 右握把（按住）** | 漂移与三档集气 | 车速 `> 12 m/s` 且转向 `> 0.25` 起漂，松开握把立即触发小喷 |
| **右 `A` / 左 `X`** | 释放氮气 | 标题与结算画面按 `A` 开始 / 再来一局 |
| **右 `B` 键** | 切换追尾 / 沙盘俯瞰视角 | 已拦截系统 Back 事件，不会误退游戏 |
| **左 `Y` 键** | 开关双手体感方向盘模式 | 双手如握方向盘倾斜手柄控制转向（已拦截系统 Back） |
| **按压任一摇杆 (`L3`/`R3`)** | 重新居中 | 按当前头显位姿与朝向重新锚定赛道与 HUD |

## 技术架构

| 模块 | 路径 | 说明 |
| --- | --- | --- |
| 纯 Kotlin 游戏逻辑 | `app/src/main/java/com/riba2534/stardrift/game/` | `Track`（闭合 Catmull-Rom 弧长采样赛道）、`Kart`（赛道坐标系物理与三档漂移状态机）、`KartAi`、`Race`、`ChaseCamera`，零 SDK 依赖，可独立跑 JVM 单测 |
| 程序化网格与纹理 | `render/Geometry.kt`、`render/KartModel.kt`、`render/Textures.kt`、`render/SceneBuilder.kt` | 后台生成赛道、护栏、拱门、水晶、极光、赛车网格及贴图，主线程逐批挂载到 `skyRoot` / `worldRoot` |
| 主循环与空间界面 | `GameController.kt`、`content/HomeStage.kt`、`audio/Sfx.kt` | ECS `RaceSystem`、HUD 与菜单 Attachment 面板、双键 Back 拦截、`SoundPool` + `MediaPlayer` 音频驱动 |
| 音频合成脚本 | `tools/gen_audio.py` | 一键重新合成 `app/src/main/assets/audio/` 下全部 13 个 WAV 音效与配乐 |

## 构建与安装

- **包名**：`com.riba2534.stardrift`
- **当前版本**：`v1.0.0`（`versionCode = 10000`）
- **环境要求**：JDK 21、Android SDK（API 35）、PICO OS 6.3+

```bash
cd StarDrift
export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 运行 JVM 单元测试（8 项：赛道闭合、AI 完赛 3 圈、三档漂移、撞墙、氮气等）
./gradlew :app:testDebugUnitTest --no-daemon

# Android Lint 检查与构建 Debug APK
./gradlew :app:lintDebug :app:assembleDebug --no-daemon

# 安装并启动到 PICO Space Pro
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 或使用 pico-cli
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.stardrift
```

## 版本记录

- **v1.0.0**：首个开源打包版本，包含全程序化霓虹赛道、3 圈 AI 对战、双摇杆与方向盘体感模式、三档漂移集气、追尾/沙盘双视角与 13 路程序化音频（8/8 JVM 单测通过）。
