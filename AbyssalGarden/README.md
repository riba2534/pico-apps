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
  <a href="https://github.com/riba2534/pico-apps/releases/download/v2.0.0/AbyssalGarden-v2.0.0-release.apk"><img src="https://img.shields.io/badge/Download-AbyssalGarden%20APK-0EA5E9?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

深海花园是 PICO Space Pro 的全沉浸潜游应用。世界按米建模，玩家可以绕过珊瑚、靠近水母、从水下进入沉船，也可以跟随一条 28 米长的鲸寻找共鸣舱。头显的六自由度追踪保留了侧身、前倾和蹲低的自然视差。

从应用库启动，等主菜单出现。首次按 A 或点「潜入深海」可自由游动，默认高画质。同一次运行中，游过一次后菜单会显示「继续潜游」。想跟鲸找沉船，直接选「鲸歌寻舱」。

### 鲸歌寻舱

1. 在主菜单选择「鲸歌寻舱」或「单手寻舱」。从鲸尾圣殿发射声呐，等待沉船的方位回声。
2. 根据面板方向和深度提示移动到水母亮带，再次探测。两个测点至少相隔 3 米，还要从侧面拉开角度。按面板提示移向亮带中心，等到可以再次探测。可选「自动跟游」，游动摇杆或按「手动接管」即恢复自由游动。
3. 鲸歌回应后，沿水路绕开峡谷壁，从两盏灯之间游入船舱。听完三声示范后，按三盏铜灯的顺序和节奏回奏。下方单环亮起时用左扳机答低音，上方双环亮起时用右扳机答高音。单手模式可用任一扳机或 A 键按节奏回答。
4. 顺序或节奏出错时只重播舱内示范。成功后，舱门两侧的珊瑚末端会亮起。可以沿双灯方向自行游回海中，也可以按「跟游出舱」，约 15 秒后绕过礁脊，到达有鱼群和光柱的开阔水道。跟游保留你的朝向，随时可手动接管。打开菜单会暂停跟游。回到航线附近再点「跟游出舱」，可从附近的航段连续返游，无需退回舱内。菜单里的「重新寻舱」会从头开始。换机位或开始巡游会退出未完成的寻舱。

### 自由探索与巡游

- 六处观景点和一个生物特写入口可直接选择。慢游时普通速度上限为 1.25 米/秒，握把加速上限为 4 米/秒。
- 巡游默认自由看，菜单可开随航转向。常速单程约 60 秒，到终点缓缓折返。摇杆游动或转向即可接管。
- 每只手可单独发出声呐，波纹在地形和生物表面传播。可见波壳有两个，较早波纹被替换后仍能触发回声。声音按当前眼位和声源的相对方向左右分配。
- 默认高档有 38 只水母、13 群共 1,488 条鱼、6 只蝠鲼、7 处热液喷口和 60 道光柱。远近模型由双眼共用，画质档位只由用户切换。切换机位时优先加载眼前的近景，每帧最多上传一个备用网格。等待期间继续显示现有模型。

## 实机画面

以下为静置的 PICO Space Pro 在 2.0 开发版用高画质调试机位取得的合成截屏，无真人佩戴。近看礁石上的管虫羽冠、沉船的铜舷窗和舱柜时，可切到慢游。鲸经过的一束光柱在中段做了柔化，鲸游走后这处光线也会保持柔和。

<p align="center">
  <img src="../assets/screenshots/abyssal-garden/whale-tail.png" alt="鲸尾形礁石与浮游水母" width="820" />
  <br />
  <sub>鲸尾圣殿，水母漂在礁石旁。</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/abyssal-garden/echo-hold.png" alt="舱内的三只回声装置" width="820" />
  <br />
  <sub>进入沉船，按三只回声装置的提示回奏。</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/abyssal-garden/whale-pass.png" alt="鲸从近处游过" width="820" />
  <br />
  <sub>鲸从近处游过。</sub>
</p>

## 手柄与空间交互

| 手柄 | 菜单中 | 潜游时 |
| --- | --- | --- |
| 左摇杆 | — | 前后游动、左右平移，可切换视线或左手导向 |
| 右摇杆 | — | 左右转向，默认每次 30°，可切换平滑转向。上下控制上浮和下潜 |
| 左 / 右扳机 | 点按面板 | 发出声呐，长按聚焦探灯。指向面板时优先点按 |
| 任一握把 | — | 冲刺，常规速度上限从 7 提高到 22 米/秒 |
| A | 潜入深海或继续潜游 | 发出声呐，单手寻舱时可回奏 |
| X | 短按或长按均可开启或停止巡游。停止后留在菜单 | 短按轮换六个观景点和生物特写，长按切换巡游 |
| B | 潜过水后可继续 | 显示或隐藏低位面板 |
| Y | 长按切换静音。潜过水后可短按返回潜游 | 短按打开菜单，长按切换静音 |
| 按下左摇杆 | 短按居中，长按在视线朝向与左手指向之间切换 | 短按居中，长按切换游动导向 |
| 按下右摇杆 | 短按居中。潜过水后可长按返回潜游 | 短按居中，长按打开菜单 |

### 退出和进度

系统返回键由应用接管。潜游时它会切换低位面板，已经潜过水时可从菜单继续。打开菜单或把应用切到后台都不等于退出。要结束应用，请在头显的系统界面关闭深海花园。

本版只在本次会话中记录寻舱阶段、回奏进度和潜游状态。场景销毁或进程结束后，请从头开始寻舱。保留应用数据升级也不会保存上次的潜游位置。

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

本机调试包输出到 `app/build/outputs/apk/debug/app-debug.apk`。发布构建输出到 `app/build/outputs/apk/release/app-release-unsigned.apk`，由仓库发布流程统一签名。侧载请按[下载与安装说明](../README.md#快速安装到-pico-头显)核对签名。

### 重新生成资源

先用 `clang++` 编译 `tools/gen_abyssal.cpp`，选项为 `-O3 -std=c++20 -pthread`，链接 `-lz`。将 `app/src/main/assets/abyssal` 作为生成器的第一个参数，运行后会更新同名网格和纹理。重建着色器时再执行下列命令。

```bash
nice -n 10 python3 tools/build_shaders.py --spatialbundle "$SPATIALBUNDLE"
```

`SPATIALBUNDLE` 指向 macOS 版 Spatial Editor 安装包内的 `Contents/MacOS/spatialbundle` 可执行文件。脚本在独立临时目录内编译八套材质，不连接头显。场景目录从 `Sources` 开始，保留应用运行时查找的 `Scenes/AbyssalShaders/Root/` 前缀。应用启动时为十个纹理输入绑定实际资源。

修改着色器时以 `tools/build_shaders.py` 为源。`--source-only` 在 `shader-project/` 写出 20 个文件，包括 `AbyssalShaders.spatialproject`、`.Component/component.json`、14 份 GLSL、场景定义和三张占位图。须保留同一工程中 `Sources/Assets/placeholder_{detail,caus,ground}.png.picometa` 三份带 `authoredConfig` 的转换设置，脚本不会重新生成它们。应用实际加载 `app/src/main/assets/abyssal.bundle`，修改着色器后需重新打包再构建。测试会读取成品网格、鱼群配对、伞缘与触须、声源和碰撞数据。

### 高档负载对照

海带按整株归入 36 米分区。按眼位到含摆动范围的分区边界测距，接近至 40 米时启用完整叶片，离开至 45 米以外才使用同株同叶的远景网格。近远档保留相同的茎、叶根、叶尖和运动参数。两眼使用同一选择。近叶保留微脉和露珠，12 到 16 米之间平滑过渡到简化光照，继续响应水流、探灯与双手声呐。

光柱网格的第二套纹理坐标包含预计算的光密度，须与同版材质包配套生成。生成时保留十路默认纹理输入。Spatial Editor 6.3.8 打包器可对这些非空输入输出十条 `MaterialLinkComponent` 路径错误。保留完整日志，检查八个材质入口、纹理采样与应用内绑定。重编后临时来源字段可能使文件摘要改变。

发行版仅记录音频或排队操作失败时的去敏告警。面板仍可显示载入耗时和场景计数。建场就绪、手柄输入、寻舱进度、逐帧间隔和取景日志只在调试版可用。验证进入应用时，还要检查前台、加载界面消失和可用的操作入口。

调试版计时先下潜，选鲸尾圣殿（`vp=1`）和高档（`HIGH`），关闭巡游、寻舱与特写，隐藏面板并静置。此时再发 `vp1` 探针。探针只开启间隔与过渡记录，不会切换位置或画质。等 `Transition name=vp1` 和静止心跳确认后，另取完整场景连续 30 秒，不截图、不做分项对照。检查每批 64 个 `UpdateNs` 间隔与前一批末时刻连续，用窗口内完整间隔数除以其总秒数，报告应用更新率及间隔分布。空间运行时的 GPU 耗时和能归属本包的提交指标单列，缺测注明。面板读数、应用更新率和物理步长均不能换算为双眼提交帧率。

调试版的 `cost` 分项对照要求保持上述状态，速度低于 0.01 米/秒，距第一观察点小于 10 厘米。从完整高档开始，依次单独隐藏光柱、海带、海床、水面和特效。特效组含光柱、喷口烟羽、气泡、闪点、悬尘、近场浮游物、海雪与两层水母。第七段 `OPEN_WATER` 同时隐藏多组对象，受测图层中只保留穹顶和水面。第八段恢复全景。每段先稳定 1 秒，再取至少 3 秒的连续更新间隔，仅用于定位开销。

调试版的 `range` 探针在同一位置交替显示完整高档、只隐藏远处海带、只隐藏远处特效和同时隐藏两组的画面。每次隐藏前后都回到完整高档。只选择整个动态边界在鲸尾圣殿观察点 18 米以外的分区。包含近景的分区、随视线移动的粒子和气泡一直保留。若头部偏移超过 10 厘米或朝向改变约 3 度，实验取消并还原场景。两种探针都不会改写设备时钟或默认画质。

## 版本记录与致谢

- **2.0.0** 加入鲸歌寻舱、慢游、自由看巡游、实眼转向、船舱碰撞、近远景模型与分区显示。
- **1.0.0** 首次发布 PICO 版本，包含双手声呐、探灯和实时水下声景。

本项目移植和改写了 [Noniv/abyssal-garden](https://github.com/Noniv/abyssal-garden) 的部分程序生成、场景布局、视角、动画和水下光学代码。上游作者为 Maksymilian Dendura，采用 MIT 许可。[版权及许可原文](app/src/main/assets/THIRD_PARTY_NOTICES.txt)随 APK 分发。PICO 场景装配、手柄输入、寻舱逻辑和离线打包管线在本项目实现。
