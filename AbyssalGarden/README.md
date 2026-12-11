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
  <a href="https://github.com/riba2534/pico-apps/releases"><img src="https://img.shields.io/badge/Download-AbyssalGarden%20APK-0EA5E9?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

深海花园是 PICO Space Pro 的全沉浸潜游应用。世界按米建模，玩家可以绕过珊瑚、靠近水母、从水下进入沉船，也可以跟随一条 28 米长的鲸寻找共鸣舱。头显的六自由度追踪保留了侧身、前倾和蹲低的自然视差。

### 鲸歌寻舱

1. 在主菜单选择「鲸歌寻舱」或「单手寻舱」。从鲸尾圣殿发射声呐，等待沉船的方位回声。
2. 根据面板方向和深度提示移动到水母亮带，再次探测。两个测点至少相隔 3 米，原地连发不能定位。可选「自动跟游」，游动摇杆或按「手动接管」即恢复自由游动。
3. 鲸歌回应后，沿水路绕开峡谷壁，从两盏灯之间游入船舱。听完三声示范后，按三盏铜灯的顺序和节奏回奏。下方单环亮起时用左扳机答低音，上方双环亮起时用右扳机答高音。单手模式可用任一扳机或 A 键按节奏回答。
4. 顺序或节奏出错时只重播舱内示范。成功后可回到鲸尾看鱼群和珊瑚的变化、再玩一轮或选择「自由探索」。打开菜单会暂停跟游，换机位或开始巡游会退出未完成的寻舱。

### 自由探索与巡游

- 六处观景点和一个生物特写入口可直接选择。慢游时普通速度上限为 1.25 米/秒，握把加速上限为 4 米/秒。
- 巡游默认自由看，菜单可开随航转向。单程常速约 60 秒，起止各有 3 秒缓动，摇杆游动或转向即可接管。
- 每只手可单独发出声呐，波纹在地形和生物表面传播。可见波壳有两个，较早波纹被替换后仍能触发回声。声音按当前眼位和声源的相对方向左右分配。
- 默认高档保留 38 只水母、12 群共 1,440 条鱼、6 只蝠鲼、7 处热液喷口和 60 道光柱。远近模型由双眼共用，画质档位只由用户切换。切换机位时优先加载眼前的近景，每帧最多上传一个备用网格。等待期间继续显示现有模型。

## 实机画面

> 以下为旧版 PICO Space Pro 实机截图，展示鲸尾、沉船和近景生态的位置。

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
| 资产与着色器 | `tools/gen_abyssal.cpp`、`tools/build_shaders.py` | C++20 生成网格、4 张纹理、地形碰撞场、障碍采样和声源坐标。Python 生成并打包 8 套自定义着色器。 |
| 游动与交互 | `garden/` | `SwimPhysics` 处理逐步碰撞和转向，`TourSpline` 控制巡游，`SonarSystem` 与 `WhaleSong` 处理声呐和寻舱。 |
| 声音 | `audio/` | 实时合成 24 kHz 立体声，包括鲸歌、热液气泡和回奏音符。 |
| 场景与界面 | `render/`、`content/`、`AbyssalController.kt` | 预读网格，按空间分区选择细节，跟踪双手、更新探灯和声呐材质。 |

## 构建与安装

包名为 `com.riba2534.abyssalgarden`，版本为 2.0.0（20000）。使用 JDK 21、Android SDK 35 和 PICO Spatial SDK 6.3.4。在当前应用目录执行以下命令，已提交的成品资源可直接构建。

```bash
nice -n 10 ./gradlew --max-workers=2 --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

本机调试包输出到 `app/build/outputs/apk/debug/app-debug.apk`。发布构建输出到 `app/build/outputs/apk/release/app-release-unsigned.apk`，由仓库发布流程统一签名。侧载请使用[正式发布页](https://github.com/riba2534/pico-apps/releases)提供的签名包。

### 重新生成资源

```bash
nice -n 10 clang++ -O3 -std=c++20 -pthread tools/gen_abyssal.cpp -lz -o /tmp/gen_abyssal
nice -n 10 /tmp/gen_abyssal app/src/main/assets/abyssal
nice -n 10 python3 tools/build_shaders.py --spatialbundle "$SPATIALBUNDLE"
```

`SPATIALBUNDLE` 指向 macOS 版 Spatial Editor 安装包内的 `Contents/MacOS/spatialbundle` 可执行文件。脚本在独立临时目录内编译八套材质，不连接头显。场景目录从 `Sources` 开始，保留应用运行时查找的 `Scenes/AbyssalShaders/Root/` 前缀。应用启动时为十个纹理输入绑定实际资源。

修改着色器时以 `tools/build_shaders.py` 为源。`--source-only` 只刷新 `shader-project/Sources/` 中的 GLSL 和场景定义。应用实际加载 `app/src/main/assets/abyssal.bundle`，需重新打包再构建。若沿用不带参数的编辑器命令行路径，仍须经共享设备排他入口执行。测试会读取成品网格、鱼群配对、伞缘与触须、声源和碰撞数据。

## 版本记录与致谢

- **2.0.0** 加入鲸歌寻舱、慢游、自由看巡游、实眼转向、船舱碰撞、近远景模型与分区显示。
- **1.0.0** 首次发布 PICO 版本，包含双手声呐、探灯和实时水下声景。

本项目移植和改写了 [Noniv/abyssal-garden](https://github.com/Noniv/abyssal-garden) 的部分程序生成、场景布局、视角、动画和水下光学代码。上游作者为 Maksymilian Dendura，采用 MIT 许可。[版权及许可原文](app/src/main/assets/THIRD_PARTY_NOTICES.txt)随 APK 分发。PICO 场景装配、手柄输入、寻舱逻辑和离线打包管线在本项目实现。
