<p align="center">
  <img src="../assets/logos/crimson-loong.png" alt="CrimsonLoong Logo" width="120" />
</p>

<h1 align="center">CrimsonLoong 赤龍</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的 1:1 巨物东方玄幻 3D 沉浸剧场</strong>
  <br />
  172 米赤龍 × 150 米霜白神龙 · 90 秒自由观影 · 三拍双龍御珠挑战
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v2.0.0/CrimsonLoong-v2.0.0-release.apk">下载 2.0.0 安装包</a> · <a href="../README.md">返回项目列表</a>
</p>

## 进入山谷

**赤龍 2.0.0** 面向 PICO Space Pro，使用 PICO Spatial SDK 6.3.4 的全沉浸场景。包名为 `com.riba2534.crimsonloong`，版本号为 `20000`。

默认从「山谷全景」开始自由观影。加载时可以先选机位和声音，加载完成后看「赤龍」控制台，按 Y 可收起或展开。进入山谷后，按 A 暂停，选「盘柱苏醒」和「近观龙首」可以看清角膜反光、虹膜、鳞片边缘和龙须。选「云巅观战」与「冰火对波」可从侧面看两股吐息的交点。切回「山谷全景」与「追珠入云」，能看到山门和瀑布上方的龙珠。

## 双龍御珠

在控制台点「双龍御珠」。挑战使用双手柄，固定 1 倍速，从影片第 55.5 秒开始，到 75 秒停在结局。连接并追踪两只手柄后，主面板会收起。按 Y 可以随时展开。判分期间手柄失追或输入中断超过 0.4 秒会暂停并清除蓄力。恢复后先松开按键，让右摇杆回中，再按 A 继续。等待左手恢复时，右手仍可在回中后转向。

1. 右手握住握把托珠，持续扣下右扳机。蓄焰达到四成后继续握住。
2. 等掌中光环变金，松开右扳机放焰，同时扣下左扳机引雷。保留右手握把，手的位置会影响交点。
3. 松开两侧扳机，继续托珠，重新扣住右扳机即可为下一拍蓄焰。放焰后 1.15 秒内可以蓄焰，期间松开不会再次发射。三拍落在 59.25、63、66.75 秒，每拍前后 0.65 秒内有效。每只手每拍只能计入一次。

| 每拍结果 | 得分 |
| --- | --- |
| 合璧，两手相差不超过 0.30 秒 | 按与鼓点的偏差及双手时间差计 71–100 分 |
| 两手都命中但相隔更久 | 45 分 |
| 只命中一手 | 20 分 |
| 错过 | 0 分 |

两次以上合璧达成「日月同辉」。其余按火、雷命中次数和交点偏向分为「赤焰凌云」「霜雷封谷」，三拍均未命中为「明珠沉潭」。不同结局会改变天色、风势、珠光与龙珠轨迹。第三拍判定后分数固定，暂停或失焦后按 A 或点「播放」可继续观看结局。到 75 秒自动停下后，再次播放回到自由观影。

控制台显示本局与本次运行的最佳得分。选「再试」重新开局，选「自由观影」或跳章结束挑战。自由观影暂停时仍可飞行、托珠和施法。

## 退出与存档

从头显应用库启动「赤龍」。暂停、收起控制台或返回自由观影后，应用仍在运行。场景会拦截返回键。要离开应用，请打开头显系统界面，使用系统提供的退出功能。具体入口随系统版本而异。

影片进度、挑战结局和最佳分数只保存在本次运行的内存中。「再试」会保留本次最佳。应用进程结束后，重新启动会从开场开始。安装更新时即使保留应用数据，也无法接续上次挑战。缓存的引雷音效不含游戏进度。

## 手柄

| 操作 | 左手 | 右手 |
| --- | --- | --- |
| 摇杆 | 朝当前视线方向平移 | 左右转向，上下升降 |
| 握把 | 加速 | 托起龙珠，引导赤龍注视 |
| 扳机 | 引雷 | 空手快扣龙吟，持珠蓄焰后松开 |
| 主键 | X 跳到下一章 | A 播放或暂停 |
| 次键 | Y 显示或收起控制台 | B 切换机位 |
| 按压摇杆 | 居中 | 居中 |

向控制台点按时会抑制场景施法。右扳机的模拟量达到 0.42 才起蓄，回到 0.18 以下才重新准备。长按期间不会连续触发。

## 实机画面

以下为 PICO Space Pro 上常规 2.0 开发版的合成截屏，头显静置，无真人佩戴。山谷远景对波时会缩小两处吐息灯光的范围。近观、持珠、追视和挑战仍保留原有范围。

<p align="center">
  <img src="../assets/screenshots/crimson-loong/dragon-portrait.png" alt="山谷中的赤龍头部近景" width="820" />
  <br />
  <sub>近观龙首，查看龙角与鳞片。</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/crimson-loong/fire-and-ice.png" alt="冰火交汇时的山谷与楼阁" width="820" />
  <br />
  <sub>山谷全景，暂停在第 64.5 秒。</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/crimson-loong/valley-temples.png" alt="山间雾带与中殿" width="820" />
  <br />
  <sub>导演巡航，暂停在第 21.2 秒。</sub>
</p>

## 构建和验证

在应用目录使用 JDK 21 和 Android SDK 35。仓库已包含生成的场景资源，日常构建无需运行生成器。

```sh
nice -n 10 ./gradlew --max-workers=2 --no-daemon --offline :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

首次配置环境时若依赖尚未缓存，去掉 `--offline`。调试包位置为 `app/build/outputs/apk/debug/app-debug.apk`，未签名发布包位置为 `app/build/outputs/apk/release/app-release-unsigned.apk`。发布签名由仓库集成流程管理。

## 素材与重建

1.0 的题材参考 [Crimson Loong](https://github.com/ChetasLua/crimson-loong/tree/264b9d1c63f298a206f53d18ddc1e49d0b10c334)。2.0 的生成器只使用本项目的曲线、几何定义、颜色、噪声和音符。构建和重建均无需旧网页或旧安装包。

| 资源 | 源代码和生成方法 |
| --- | --- |
| 41 个网格、实例表、轨迹与镜头文件 | `tools/forge.py` 的 `dragon`、`valley` 和 `film` 生成放样龙首、曲管枝角、山壁、楼阁、双龙脊线与龙珠轨迹。每棵树只有一条变换记录 |
| 58 张材质图与 2 张天空图 | `textures` 用交错鳞缘、径向虹膜、岩层和周期噪声构造。颜色与法线保留高频细节，粗糙度、金属度和发光通道独立过滤 |
| 4 个音频文件 | `music` 合成 32 千赫兹立体声配乐、锣声及两种龙吟。引雷声在设备端由 `ScoreAudio.kt` 合成 |
| 1 个程序纹理缓存 | `ProceduralWonderTextures.kt` 生成 17 张光效、雾、水面与植被图。`WonderPackTest` 比较解压前后的逐像素结果 |

使用 `uv` 运行生成器，依赖版本写在脚本开头。重建会覆盖同名文件。重建后重新构建安装包，再执行校验。

```sh
nice -n 10 uv run tools/forge.py
CRIMSON_BAKE=1 nice -n 10 ./gradlew --max-workers=2 --no-daemon --offline :app:testDebugUnitTest --tests '*WonderPackTest' --rerun-tasks
```

以下校验在空临时目录独立生成 105 个文件，逐个比对摘要，再检查安装包内全部 106 个场景资源。发布包中由 Android 构建工具写入的两项基准配置单独列出。

```sh
nice -n 10 uv run tools/forge.py --verify --apk app/build/outputs/apk/release/app-release-unsigned.apk
```

## 调试、实拍与性能读数

两个版本的面板都显示场景更新回调的「更新/秒」。它和系统运行时帧率、双眼实际提交帧率是不同的量，后两者需要分别测量。

仅调试版输出诊断日志。`CrimsonWorld` 记录建场分段用时，解码与上传可能重叠。`CrimsonFrames` 记录原始更新间隔、片钟、机位、面板、播放状态、动作采样和蒙皮上传次数。`CrimsonInput` 与 `CrimsonMetrics` 可能含手柄输入、挑战成绩和头部定位信息，分享前请脱敏。发行版的应用日志仅保留不含异常详情的音频故障提示。

静置头显在指定机位截取的是该开发版本的合成画面。对比时应注明版本、机位、片钟和面板状态。实戴视野、双目舒适度、手柄判分和触觉需另行验证。
