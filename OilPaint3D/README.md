<p align="center">
  <img src="../assets/logos/oil-paint-3d.png" alt="OilPaint3D Logo" width="120" />
</p>

<h1 align="center">OilPaint3D 立体油画世界</h1>

<p align="center">
  <strong>走进活着的 3D 厚涂油画世界：极光雪原 × 金秋森林</strong>
  <br />
  512px 非预乘厚涂笔触图集 · 可步入北欧壁炉画室 · 空中 3D 油画挥笔与 L/R 方位空间声景
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v1.0.0/OilPaint3D-v1.0.0-debug.apk"><img src="https://img.shields.io/badge/Download-OilPaint3D%20v1.0.0%20APK-D97706?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**OilPaint3D（立体油画世界）** 是面向 PICO Space Pro（4160×2176，Full Stage）打造的全沉浸 6DoF 立体油画体验，收录 **Aurora（极光雪原）** 与 **Autumn wood（秋日森林）** 两幅可自由漫步的立体油画卷。画面完全由程序化厚涂笔触图集与线性 HDR 顶点色构成，无需外部 3D 模型文件。

你可以第一人称走入画中，也可以随时一键「退后赏画（Step Back）」以 5.3m 旁观旅人手提暖灯走过雪脊或金秋林径；更可以步入北欧画室木屋围炉赏窗外极光，在秋日清溪原木小桥上听水流与林鸟，或抬手用右扳机在三维空间中凌空挥洒立体油画丝带。

### 核心特性

- **8 格 512px 大师画刀肌理与零黑边渲染**：8 核并行生成 `2048×1024` 非预乘厚涂笔触图集（平刷、宽刮刀、干刷飞白、羽刷、点彩等）与丝滑光晕图集，配合精确 IEC 61966-2-1 `sRGB → Linear` 色彩管线。
- **Aurora 极光雪原 + 可步入北欧画室木屋**：同心旋转星夜天穹、青金流星、2,400 笔峡湾极光倒影、近场 0.6–4.2m 冰晶视差；木屋内含原木桁架、立体石砌壁炉与跳动火焰火星、~140 笔触微型极光画、三脚画架调色盘、冒热气陶杯、织毯上均匀呼吸的橘猫与透光冰霜窗格。
- **Autumn wood 秋日森林 + 清溪木桥生态**：走廊相对晨雾与 120 道丁达尔光柱、蜿蜒金琥珀清溪与可行走拱形原木小桥（踩桥自动切换木板脚步声）、14 只拍翼飞鸟、110 簇毒蝇伞/鸡油菌蘑菇、220 簇点彩野花与 Hero Oak 巨橡板根。
- **6DoF 空中厚涂画笔与方位化空间声景**：192 槽零 GC 3D 空中油画丝带（双击左扳机轻拂消融）、Aurora 极光涟漪 / Autumn 金秋落叶与花粉旋涡；15 个 44.1kHz 立体声 WAV 合成声景支持随头显朝向实时 L/R 方位平移（壁炉柴火、清溪水流、林鸟啁啾）。

## 实机画面

> 以下截屏采自 PICO Space Pro（2560×1440 空间截屏，对应 R5 真机验收基线，Aurora 52–65 FPS / Autumn 55–87 FPS）；当前 `v1.0.0` 已进一步完成北欧画室木屋精修、星夜流星、秋林清溪木桥、飞鸟与微距花菇及双手柄 6DoF 空中画笔升维，源码已通过全部 25 项单测与 Lint 校验。

<p align="center">
  <img src="../assets/screenshots/oil-paint-3d/aurora-ridge.jpg" alt="Aurora 极光雪脊" width="820" />
  <br />
  <sub>Aurora 极光雪原：手提暖灯的蓝斗篷旅人漫步于厚涂针叶林与极光夜空下</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/oil-paint-3d/aurora-cabin.jpg" alt="Aurora 北欧木屋" width="820" />
  <br />
  <sub>温暖木屋外观：透光窗格、敞开木门与雪地提灯暖色散射</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/oil-paint-3d/autumn-trail.jpg" alt="Autumn wood 秋日林径" width="820" />
  <br />
  <sub>Autumn wood 秋日森林：厚涂红黄秋叶、走廊晨雾与林间漫游旅人</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/oil-paint-3d/autumn-sunbeams.jpg" alt="Autumn wood 第一人称林隙光柱" width="820" />
  <br />
  <sub>第一人称走入画中：丁达尔光柱穿透秋叶树冠与满地厚涂落叶</sub>
</p>

## 手柄与空间交互

| 按键 / 动作 | 功能 | 视觉 / 声效 / 震动反馈 |
| --- | --- | --- |
| **左摇杆** | 相对头显朝向平滑漫游（径向死区 0.14 + 惯性启停） | 雪地 / 落叶 / 木屋及木桥木板脚步声 + 左右手交替轻震 |
| **左 / 右握把** | 冲刺（Sprint） | 步频加快，与扳机彻底解耦 |
| **右摇杆 左右** | **30° 舒适瞬转**（默认防眩晕）/ **平滑转向**（HUD 切换） | 围绕实时头显 XZ 位置旋转零公转眩晕 + 右手清脆轻震 |
| **右摇杆 上下** | 无级调节 **退后赏画距离（`0m ↔ 5.3m ↔ 11.5m`）** | 木屋室内自动限制相机不穿墙 |
| **右扳机 / 挥动** | **空中 3D 厚涂油画挥笔 + 场景诗意奇景**（HUD 射线自动隔离） | Aurora 极光幕涟漪与提灯暖晕；Autumn 卷起金秋落叶与 180 颗金色花粉旋涡 |
| **左扳机** | 纯氛围静赏（提灯暖光 / 秋日微风）；**双击（≤0.38s）**消融全部空中笔触 | 柔和光尘消融 + 左手轻震 |
| **右 `A` 键** | 跳跃 | 柔和抛物线重力 + 跳跃风声 + 起跳 / 落地触觉反馈 |
| **左 `X` 键** | 轮换精选地标机位 | Aurora（雪脊 / 木屋 / 壁炉 / 双峰）<br>Autumn（林径 / 清溪木桥 / 阳光空地 / 密林光柱 / 红枫幽径） |
| **右 `B` 键** | **短按**：切换第一人称 ↔ 5.3m 退后赏画<br>**长按（0.55s）**：切换 Aurora ↔ Autumn wood | 长按 0.24s 轻触预告，0.55s 双手脉冲确认 + 切画钟声 |
| **左 `Y` 键** | 显示 / 隐藏左下角自适应玻璃画室 HUD | 隐藏后获得 100% 纯净画卷视野 |
| **按压左 / 右摇杆** | 智能复位站位与朝向并重新居中 | 双手确认震动 |

## 技术架构

| 模块 | 路径 | 说明 |
| --- | --- | --- |
| 油画算法与地形核 | `app/src/main/java/com/riba2534/oilpaint3d/oil/` | `OilMath` / `Noise`（8 格笔形场）、`OilColor`（三阶明暗、晨雾、线性解码）、`TerrainModels`（雪脊、木屋碰撞、秋溪木桥）、`Locomotion` |
| 双手柄与交互物理池 | `app/src/main/java/com/riba2534/oilpaint3d/interaction/` | `StickAndTurnProcessor`、`ButtonGestureStateMachine`、`PanelRayGuard`、`SpatialBrushRingBuffer`（192 槽零 GC）、`SceneMagicSimulation` |
| 程序化厚涂渲染 | `render/`、`scene/` | `BrushAtlas`（512px 笔触图集）、`SkyAndGroundTextures`（4K 天空）、`AuroraCabinBuilder`、`AuroraSceneBuilder`、`AutumnSceneBuilder`、`WandererBuilder` |
| 空间声景与 SDK 绑定 | `audio/`、`OilPaintController.kt`、`content/HomeStage.kt`、`tools/gen_audio.py` | 双 `MediaPlayer` + 方位化鸟鸣 + 15 个 44.1kHz 程序化 WAV 音频 |

## 构建与安装

- **包名**：`com.riba2534.oilpaint3d`
- **当前版本**：`v1.0.0`（`versionCode = 10000`）
- **环境要求**：JDK 21、Android SDK（API 35）、PICO OS 6.3+

```bash
cd OilPaint3D
export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 运行 JVM 单元测试（25 项）
./gradlew :app:testDebugUnitTest --no-daemon

# Android Lint 检查与构建 Debug APK
./gradlew :app:lintDebug :app:assembleDebug --no-daemon

# 安装并启动到 PICO Space Pro
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 或使用 pico-cli
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.oilpaint3d
```

## 版本记录与致谢

- **v1.0.0**：首个开源打包版本，集成 512px 大师画刀笔触图集、Aurora 极光雪原与北欧画室木屋、Autumn wood 清溪木桥与微距生态、6DoF 空中画笔与空间声景（25/25 JVM 单测通过）。
- **视觉灵感致谢**：立体厚涂油画与极光/秋林双主题概念致敬开源 Web 作品 **Oil paint**，全部 Kotlin/PICO Spatial SDK 程序化网格、笔触图集、木屋/生态建造器、音频与 6DoF 交互均为独立实现。
