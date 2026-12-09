<p align="center">
  <img src="../assets/logos/abyssal-garden.png" alt="AbyssalGarden Logo" width="120" />
</p>

<h1 align="center">AbyssalGarden 深海花园</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的全沉浸 3D 深海生物发光世界</strong>
  <br />
  8 套自定义 GLSL ShaderGraph 材质 · 28 米深海幽灵巨鲸 · 6DoF 生物声呐共鸣与 24 kHz 立体声水下声景
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v1.0.0/AbyssalGarden-v1.0.0-debug.apk"><img src="https://img.shields.io/badge/Download-AbyssalGarden%20v1.0.0%20APK-0EA5E9?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**AbyssalGarden** 是面向 PICO Space Pro（4160×2176，Full Stage）重构的立体深海奇观应用，视觉灵感源自开源 WebGPU 体验 [Abyssal Garden](https://noniv.github.io/abyssal-garden/)，并扩展为全尺度 6DoF 沉浸式海底生态世界。

进入场景后，你置身于 256×60×256 的 3D 峡谷地形之中：抬头可见透过斯涅尔之窗（Snell's Window）斜射的 60 道羽化丁达尔光束，28 米深海幽灵巨鲸携发光星图神经纹路从头顶缓缓巡游；脚下是牢牢扎根海床的巨型海带林、38 只精修发光水母、1,440 条趋光鱼群、6 只滑翔蝠鲼、7 处金青色热液荧光喷口与古老沉船。

### 核心特性

- **8 套自定义 GLSL ShaderGraph 材质**：离线打包至 `app/src/main/assets/abyssal.bundle`（0 新增运行时 PSO），涵盖 `AbyssalSolid`（12 类地形/珊瑚/海绵/沉船与动态发光岩脉）、`AbyssalFlora`（柔韧露珠海带与海扇）、`AbyssalCreature`（鱼群/蝠鲼/巨鲸双材质）、`AbyssalJelly`、`AbyssalWater`（RGB 色散斯涅尔之窗）、`AbyssalSky`、`AbyssalFx`（近场 0.5–4m 浮游星点与光尘）及 `AbyssalInteract`（双手微光、22m 探灯与声呐波环）。
- **28 米深海幽灵巨鲸与三重声呐共振**：巨鲸沿 92 秒 6 节点闭环 Catmull-Rom 开放水域轨迹巡游（离线 SDF 验证全程无穿模）；发射生物声呐后，波纹依次激励水母群、蝠鲼与深海巨鲸，触发巨鲸从头至尾级联流光与 4 次谐波鲸歌回应。
- **24 kHz 零 GC 实时水下声景**：`AbyssalSoundSynthesizer` 实时合成暗涌、深度滤波、D 大九和弦、洞穴混响、4 声部气泡，以及巨鲸低频水压、热液喷口噼啪与近距水母玻璃铃音三路空间近距声层。
- **三档画质护栏（High / Medium / Low）**：默认 47 实体满特效运行，可在菜单平滑切换至 Medium（45 实体）或 Low（36 实体 + 着色器纹理降采样）。

## 实机画面

> 以下截屏采自 PICO Space Pro（2560×1440 空间截屏，对应真机验收基线）；当前 `v1.0.0` 已进一步加入 28m 幽灵巨鲸、热液喷口、微距海床生态、近场浮游视差及双手柄声呐/探灯系统，源码已通过全部 31 项单测与 Lint 校验。

<p align="center">
  <img src="../assets/screenshots/abyssal-garden/whale-sanctuary.jpg" alt="鲸尾圣殿与发光水母" width="820" />
  <br />
  <sub>鲸尾圣殿：发光水母、巨型海带林与水下焦散光影</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/abyssal-garden/shipwreck-canyon.jpg" alt="深海沉船峡谷与蝠鲼" width="820" />
  <br />
  <sub>沉船峡谷：上方滑翔蝠鲼、悬挂木质古沉船与幽蓝深海峡谷</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/abyssal-garden/bio-closeup.jpg" alt="生物荧光近景生态" width="820" />
  <br />
  <sub>海底微距生态：多形态水母伞盖触须、管状珊瑚与深海海绵</sub>
</p>

## 手柄与空间交互

| 按键 | 菜单态（MENU） | 潜游态（DIVING） | 长按（`>0.45s`） / 说明 |
| --- | --- | --- | --- |
| **左摇杆** | 静止 | **3D 自由游动**（前后推进 / 左右平移） | 2D 径向死区 + 幂函数曲线；支持「视线朝向 / 左手指向」切换 |
| **右摇杆 左右** | 静止 | **舒适水平转向**（默认分段 30° / 可切平滑） | 主轴隔离防垂直误漂；分段转向附清脆罗盘微震 |
| **右摇杆 上下** | 静止 | **轻柔上浮 / 下潜** | 上浮高频气泡声 + 右手微震；下潜低沉气泡声 + 左手微震 |
| **左 / 右扳机** | 点击空间 UI | **发射对应手深海生物声呐脉冲** | 指向可见 HUD 自动让位给 UI；长按（`>0.30s`）聚焦 22m 深海强光探灯 |
| **左 / 右握把** | — | **水流推进冲刺加速**（`7 → 22 m/s`） | 伴随水流推力声、海洋雪流线拉长与持握手流体脉动震动 |
| **右 `A` 键** | 进入深海 / 继续潜游 | **一键发射生物声呐脉冲** | 单手盲操触发，不与 HUD 射线冲突 |
| **左 `X` 键** | 开启 60s 自动巡游 | **短按：轮换 6 大奇观视角 + 生物特写** | **长按**：开启 / 关闭 60 秒深海全景自动巡游 |
| **右 `B` 键** | 继续潜游 | **隐藏 / 显示低位 HUD 与键位提示卡** | 双重防退出拦截，不会误退应用 |
| **左 `Y` 键** | 返回潜游 | **短按：打开 / 关闭主菜单** | **长按**：静音 / 开启程序化水下声景 |
| **左摇杆按压 (`L3`)** | 重置居中 | **短按：重置朝向与居中** | **长按**：切换游动导向（视线朝向 ↔ 左手指向） |
| **右摇杆按压 (`R3`)** | 重置居中 | **短按：重置朝向与居中** | **长按**：打开 / 关闭主菜单 |

## 技术架构

| 模块 | 路径 | 说明 |
| --- | --- | --- |
| 资产与着色器管线 | `tools/gen_abyssal.cpp`、`tools/build_shaders.py`、`shader-project/` | C++20 多线程离线生成 4 张高清程序化纹理、256×60×256 峡谷 SDF 与 36 份 `ABYM` 网格；打包 8 套 GLSL ShaderGraph 至 `abyssal.bundle` |
| 纯 Kotlin 领域核心 | `app/src/main/java/com/riba2534/abyssalgarden/garden/` | 3D SDF 碰撞（`CollisionField`）、60s 巡游样条（`TourSpline`）、游动物理（`SwimPhysics`）、蝠鲼与 28m 巨鲸轨迹（`MantaOrbit` / `LeviathanOrbit`）、手柄输入与双波槽声呐系统（`SonarSystem`） |
| 实时空间声景 | `app/src/main/java/com/riba2534/abyssalgarden/audio/` | `AbyssalSoundSynthesizer` + `AbyssalAudioEngine`，24 kHz 立体声零 GC 合成 |
| 3D 渲染与空间界面 | `render/`、`content/`、`platform/` | 异步分帧 ECS 装配、三档画质裁剪、双层 Back 防退出与低位中文空间面板 |

## 构建与安装

- **包名**：`com.riba2534.abyssalgarden`
- **当前版本**：`v1.0.0`（`versionCode = 10000`）
- **环境要求**：JDK 21、Android SDK（API 35）、PICO OS 6.3+

```bash
cd AbyssalGarden
export JAVA_HOME="<path-to-jdk-21>"
export ANDROID_HOME="<path-to-android-sdk>"

# 运行 JVM 单元测试（31 项）
./gradlew :app:testDebugUnitTest --no-daemon

# Android Lint 检查与构建 Debug APK
./gradlew :app:lintDebug :app:assembleDebug --no-daemon

# 安装并启动到 PICO Space Pro
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 或使用 pico-cli
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.abyssalgarden
```

<details>
<summary>离线重新生成网格、纹理与 ShaderGraph Bundle（可选）</summary>

```bash
# 重新生成全部 ABYM 网格与 4 张程序化 PNG 纹理
clang++ -O3 -std=c++20 -pthread tools/gen_abyssal.cpp -lz -o /tmp/gen_abyssal
/tmp/gen_abyssal app/src/main/assets/abyssal

# 重新编译 8 套自定义 GLSL ShaderGraph（需要 pico-cli）
python3 tools/build_shaders.py
```

</details>

## 版本记录与致谢

- **v1.0.0**：首个开源打包版本，集成 8 套 GLSL ShaderGraph、28m 幽灵巨鲸、热液喷口、微距海床生态、双手柄声呐/探灯与 24 kHz 空间声景（31/31 JVM 单测通过）。
- **视觉灵感致谢**：核心深海生物发光概念受 [noniv/abyssal-garden](https://noniv.github.io/abyssal-garden/) 启发，全部 PICO Spatial SDK 代码、C++ 离线资产管线、GLSL ShaderGraph 与 6DoF 交互系统均为独立重构实现。
