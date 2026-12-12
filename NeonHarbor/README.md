<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" alt="雾港夜行" width="116" />
</p>

# 雾港夜行 · NeonHarbor

从九里面馆的一碗热汤旁出发，穿过雨中的鱼市，沿高架走到码头。想看街景，可以在电台换个频道，从天桥另一端绕回面馆。想找条路线，就跟着导航条依次敲响四座声标，点亮灯塔。

这是面向 PICO Space Pro 的离线全沉浸应用，使用 PICO Spatial SDK 6.3.4，目标系统为 PICO OS 6.3.1。包名为 `com.riba2534.neonharbor`，版本为 2.1.0（20100）。

[安装与启动](#安装与启动) · [四声归港](#四声归港) · [漫游](#漫游) · [暂停、重来与退出](#暂停重来与退出) · [实机画面](#实机画面) · [从源码构建](#从源码构建)

## 安装与启动

雾港单独发布。发布后可从 [2.1.0 发布页](https://github.com/riba2534/pico-apps/releases/tag/neon-harbor-v2.1.0)下载 [NeonHarbor-v2.1.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/neon-harbor-v2.1.0/NeonHarbor-v2.1.0-release.apk) 和同版 [SHA256SUMS.txt](https://github.com/riba2534/pico-apps/releases/download/neon-harbor-v2.1.0/SHA256SUMS.txt)，按[核验与安装说明](../README.md#快速安装到-pico-头显)操作。无需先装其他游戏。

发行包是不可调试、非测试的 Release 构建，沿用首版的 Android 开发证书（Android Debug）签名，仅供侧载，未使用商店发行签名。覆盖安装前请核对包名相同、签名匹配、版本码不降低。遇到签名不符或降级提示，请停止安装，保留原应用和数据。

从头显应用库打开「雾港夜行」。街区加载后，点「导航 X」或按手柄 X 打开地图。上方列出按键和下一站提示，下方可直接选择地点。首次进入默认站姿，坐下后点「切至坐姿」，站起后点「切至站姿」。需要重新对正时点「居中」。

## 四声归港

1. **鱼市**在面馆门外。点「收起地图」，跟着导航条的方向和距离找红色圆钮。靠近声标后扣任一扳机，或用手柄控制画面里的指尖按下红钮。
2. **轨道**在高架下。第二声响起后，夜班列车会加速。
3. **船坞**在水边。敲响第三座声标后，沿任一侧楼梯上桥。
4. **天桥**上的声标是最后一站。第四声响起，灯塔亮起。

声标柱上的一至四条竖灯对应站点顺序。敲错会提示下一站，进度不变。打开地图也不会清零。瞬移后如果指尖已经碰到红钮，请移开再按。

**没有手柄时**，用地图上的「前往声标」到下一站，再点「敲响」。依次做四次，两次敲击至少间隔 0.42 秒。在地图里选「电台」，再点「导航 X」打开地图，就能点「换台」。

## 漫游

| 操作 | 动作 |
| --- | --- |
| 左摇杆 | 沿视线前后走，左右平移。接近竖直仰视或俯视时先放平视线 |
| 右摇杆横推 | 每次转动 30°，回中后可再转 |
| A | 向前瞬移 1.65 米，途中有障碍会取消。接近竖直仰视或俯视时先放平视线 |
| B | 暂停或继续 |
| X | 打开地图，再按可收起。双手柄连接且未暂停时可隐藏全部界面 |
| Y 或按下任一摇杆 | 在原地重新居中，面向港口方向 |
| 任一扳机 | 在同层声标 1.48 米内敲响，或在电台大旋钮 1.28 米内换台 |
| 用手柄控制指尖 | 轻触碗沿、按下声标红钮，或触碰电台旋钮切换船队报时、灯塔晚钟和码头和弦 |

地图打开时，用面板上的「左转」「瞬移」「右转」移动。要用摇杆行走或用扳机操作场景，请先收起地图。只有双手柄跟踪正常且未暂停时才可选「全部隐藏」，按 X 唤回。

面板被近处物体挡住时，可以转向空处或退开一步。如果按住时面板移位或跟踪中断，请松开再点。失焦时场景和声音停止，回来后先松开按键并让摇杆回中。

## 暂停、重来与退出

- 按 B 或点地图上的「暂停」。收起地图不会解除暂停，点「继续」或再按 B 恢复。
- 点「重来」回到面馆，声标进度归零。应用不保存位置、姿态或进度，进程结束后再打开会从面馆开始。
- 手柄 Home 键可返回系统共享空间。没有手柄时使用系统主页入口。返回主页不保证结束进程，关闭应用请用系统界面。应用没有单独的退出按钮，系统返回键也不会关闭地图或退出应用。

## 实机画面

以下九张是同一台 PICO Space Pro 上 2.1.0 开发版的合成截屏。头显静置，无人佩戴或持柄，通过调试指令选取机位、切换姿态和打开地图。图中坐姿、站姿指应用内的视点高度。部分近景的导航提示贴近或超出截图上沿。

<p align="center">
  <img src="../assets/screenshots/neon-harbor/market-entrance.png" alt="从街口望向九里面馆，花茶摊和电台分列两侧" width="820" />
  <br />
  <sub>夜市街口。跟着上方的鱼市提示，找面馆门外的第一座声标。</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/neon-harbor/map.png" alt="电台前的九里街地图，列出地点、前往声标、敲响、换台、切至坐姿、暂停和重来" width="520" />
  <br />
  <sub>站姿机位的原生方图。地图上方是操作提示，下方可直接前往声标。</sub>
</p>

<table>
  <tr>
    <td align="center"><img src="../assets/screenshots/neon-harbor/noodle-bowl.png" alt="木托盘上的汤面，筷子架在碗沿，勺子在左侧" width="420" /><br />九里面馆 · 站姿俯看汤碗</td>
    <td align="center"><img src="../assets/screenshots/neon-harbor/fish-stall.png" alt="灯笼下摆着鲜鱼，左边是面馆的柜台" width="420" /><br />檐下的鱼摊 · 导航条提示鱼市在左边</td>
  </tr>
  <tr>
    <td align="center"><img src="../assets/screenshots/neon-harbor/radio.png" alt="电台的 740 刻度、红色指针和大旋钮" width="420" /><br />电台 · 触碰大旋钮或扣扳机换台</td>
    <td align="center"><img src="../assets/screenshots/neon-harbor/repair-shop.png" alt="修理铺的齿轮、分格零件盘和抽屉" width="420" /><br />修理铺 · 柜台上的零件盘</td>
  </tr>
  <tr>
    <td align="center"><img src="../assets/screenshots/neon-harbor/underpass.png" alt="高架下运货的小车，灯光映在积水里" width="420" /><br />地面机位 · 从桥下看向潮汐港</td>
    <td align="center"><img src="../assets/screenshots/neon-harbor/water-station.png" alt="水站前的红舷船和水面的灯光" width="420" /><br />沿岸坐姿机位 · 水站前的船只</td>
  </tr>
</table>

<p align="center">
  <img src="../assets/screenshots/neon-harbor/bridge.png" alt="从天桥看水道、船只和潮汐电台，右侧有一座红钮声标" width="820" />
  <br />
  <sub>天桥机位。桥面上的红钮是第四站，图中导航仍指向桥下的第一站。</sub>
</p>

开发版指令演示覆盖了四站敲击、错序提示、打开地图后保留进度、暂停与继续、重来归零，以及从地面下穿、登上 3.4 米高的天桥再回到地面。夜市和天桥另行计时，见[开发版更新间隔](../README.md#开发版更新间隔)。截图和计时无法说明发行包性能、双眼显示、真实手柄操作、眩晕或听感。

## 从源码构建

在本目录使用 JDK 21、Android SDK 35、Build Tools 35.0.0 和项目内的 Gradle Wrapper。设置 `JAVA_HOME` 与 `ANDROID_HOME` 后执行下列命令。依赖源为 Google、Maven Central 与项目配置中的 PICO 软件仓库。

```sh
nice -n 10 ./gradlew --max-workers=2 --no-daemon \
  :app:testDebugUnitTest :app:testReleaseUnitTest \
  :app:assembleDebug :app:assembleRelease :app:lintDebug :app:lintRelease
```

调试包在 `app/build/outputs/apk/debug/app-debug.apk`，标准未签名发布包在 `app/build/outputs/apk/release/app-release-unsigned.apk`。发布包需要由发行流程统一签名。所有网格、图标和着色器都已入库，常规构建无需任何生成工具。

### 离线核验与回放

`tools/verify.py` 用实际三角面连续检查两层环线、楼梯两侧和鱼市后巷的身体净空，覆盖到脚底以上 2.11 米，并校验雨滴轨迹、轮胎支承、贴图和素材摘要。`tools/splash.py` 在主机 OpenGL 上比较有无遮挡时一个周期内的水圈强度和湿度。`tools/look.py` 用同一份网格、颜色、纹理与着色器在主机 OpenGL 上渲染单眼静帧。它固定了动态物体的位置，画面标有 OFFLINE。色调、双眼深度、实际帧率和控制器体验需在头显另测。

```sh
export OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1 VECLIB_MAXIMUM_THREADS=1
art() {
  nice -n 10 uv run --no-project --python 3.13 --with numpy==2.5.5 \
    --with pillow==13.0.0 --with moderngl==5.13.0 python3 "$@"
}
art tools/verify.py
art tools/splash.py
art tools/panelproof.py
art tools/mistproof.py
art tools/look.py "$HOME/Downloads/NeonHarbor-Offline"
nice -n 10 uv run --no-project --python 3.15 python3 tools/audit.py \
  app/build/outputs/apk/debug/app-debug.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
```

### 两个变体的材质

两种构建从相同的[着色器源码](tools)生成 Surface、Quay 和 Mist，运行时从包内的 `assets/harbor.bundle` 加载。

- **发行版（Release）** 使用 `app/src/main/assets/harbor.bundle` 和原生头手跟踪。只保留加载、更新统计和故障提示，不记录操作、位姿、游戏进度或逐帧间隔。
- **调试版（Debug）** 用 `app/src/debug/assets/harbor.bundle` 覆盖同名主资源。检视机位使用额外的 `basis` 参数校正视角，居中后复原。[回放接收器](app/src/debug/java/com/riba2534/neonharbor/Replay.kt)要求调用方有系统 DUMP 权限。此接收器、检视材质和逐帧采样器都不进入发行包。

`tools/audit.py` 比较两个 APK 和各自的材质源文件，检查检视参数、路径残留和调试代码。`tools/panelproof.py` 使用调试版单测导出的面板位置，检查双眼到导航条与地图的视线。`tools/mistproof.py` 检查雨丝、灯晕和蒸汽是否遮住面板。

## 场景与素材再生成

- `tools/city.py`、`market.py`、`goods.py`、`port.py`、`marine.py`、`shore.py`、`detail.py` 和 `mesh.py` 生成几何、手绘字形笔画、碰撞轮廓、表面噪声、接触阴影与两层反射光源分布。每个 `.nh` 文件含 36 字节头、48 字节交错顶点和 32 位三角索引。
- `tools/occlude.cpp` 用层级包围盒和每顶点 20 条短射线烘焙静态遮蔽。面馆与餐具用临时的粗轮廓投射遮蔽，让封口和接缝的细节调整不打乱远处三角面的分组。所有实际顶点仍按自己的位置和法线受光。每次从原始网格开始，只烘焙一次。
- 三份餐具的碗足和封底汤勺落在 1.0355 米高的托盘上，两根筷子跨过两侧碗沿。托盘平面与倒角分开计算法线。平面沿用木材类别，纹理坐标以碗足为原点记录米制偏移，供双眼共用同一处接触阴影。`tools/verify.py` 从生成后的网格检查支撑和坐标。
- 每碗 19 对蒸汽从 1.135 米的汤面升起，各对四角使用同一相位，横向摆幅限制在碗口内。材质在上下边缘及升降循环交接时渐隐。`tools/mistproof.py` 检查上下边缘、发光中心及两眼面板前的透明片。
- `tools/pack.py` 调用 Spatial Editor 的离线编译器，构建 Surface、Quay 和 Mist 三个图材质。按需将环境变量 `SB` 指向 `spatialbundle` 可执行文件的绝对路径。打包过程清理材质源与索引中的机器路径。编译器生成内部标识，重复编译的 bundle 不保证二进制一致。
- `tools/icon.py` 对原创灯塔图形直接求解轮廓距离，生成两个透明图层、两张有符号距离场图和合成图标。
- `Walk.kt` 和 `Shift.kt` 负责双层可达性、移动、声标、输入边沿、更新统计和共享可见性。`Scenery.kt` 分段加载静态网格，双手复用网格，远处小物件带滞回隐藏。街面的反光来自视角相关的分层投影，车船使用局部近似。`Sound.kt` 实时合成立体声，按听者方向、距离和棚顶遮蔽混音。

需要重制素材时，在前述环境下依次执行。先检查变化，再更新 `tools/assets.sha256` 并重跑测试。中间文件保存在系统临时目录。

```sh
work="$(mktemp -d)"
nice -n 10 clang++ -std=c++17 -O2 -ffp-contract=off tools/occlude.cpp -o "$work/occlude"
art tools/city.py
art tools/city.py --proxies "$work"
(cd app/src/main/assets && nice -n 10 "$work/occlude" "$work")
art tools/panels.py
art tools/icon.py
nice -n 10 uv run --no-project --python 3.15 python3 tools/pack.py
nice -n 10 uv run --no-project --python 3.15 python3 tools/pack.py --review
art tools/verify.py --record
```

## 授权与依赖

街区布局、店名、中文笔画、建模、图标、材质程序和音效均为本项目原创，遵循仓库根目录的 [MIT 许可](../LICENSE)。不包含游戏数据、外部模型、字体或录音。Gradle Wrapper、AndroidX、Kotlin 和 PICO Spatial SDK 保留各自的许可与使用条款。Python、ModernGL、Pillow、NumPy 和离线 C++ 工具只用于生成或校验，不随应用分发。
