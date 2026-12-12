<p align="center">
  <img src="../assets/logos/oil-paint-3d.png" alt="OilPaint3D Logo" width="120" />
</p>

<h1 align="center">OilPaint3D 立体油画世界</h1>

<p align="center">
  <strong>极光雪原 × 金秋森林 · 借火入画</strong>
  <br />
  512px 非预乘厚涂笔触图集 · 可步入北欧壁炉画室 · 空中 3D 油画挥笔与 L/R 方位空间声景
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 这是什么

**OilPaint3D（立体油画世界）** 是面向 PICO Space Pro（4160×2176，Full Stage）打造的全沉浸 6DoF 立体油画体验，收录 **Aurora（极光雪原）** 与 **Autumn wood（秋日森林）** 两幅可自由漫步的立体油画卷。画面完全由程序化厚涂笔触图集与线性 HDR 顶点色构成，无需外部 3D 模型文件。

你可以第一人称走入画中，也可以随时一键「退后赏画（Step Back）」以 5.3m 旁观旅人手提暖灯走过雪脊或金秋林径；更可以步入北欧画室木屋围炉赏窗外极光，在秋日清溪原木小桥上听水流与林鸟，或抬手用右扳机在三维空间中凌空挥洒立体油画丝带。

### 借火入画

1. 选「借火入画」到画室，右扳机点画架右下的金盏，松开扳机。
2. 从任一端按住右扳机沿亮点描线，画到另一端再松手。共三笔，方向影响极光的倾斜和流向，扳机压力影响油彩厚度、光幕宽度与亮度。每笔会显出一层水色。偏离后松手再试，左下青钮或「撤销一笔」可退回上一笔。
3. 用「斜看油彩」和「窗边看光」近看画布和北窗，再选「去溪桥」。用右手瞄准目标湾金环中心，按住右扳机引流，偏了可重新瞄准。松开后沿用最后一次方向，也可点左右湾按钮修正。三片叶中至少两片归湾即完成。可以「桥桩分流」换个角度观察，也可以「重试引流」。
4. 「回画室赏画」看叶印。「再画一幅」会换一套路线与颜色，覆盖当前挑战进度。「自由画」回到空中画笔，单独清笔不影响画布。完成的笔触、挑战进度和结果保存在本机。中断的湿笔不计分，引流中退出应用会回到该轮起点。结算后重开「再看溪桥」可查看每片叶子的落点。旧版只保存了归湾数量，回看时按数量分开放置。

「辅助蘸金」「顺向描线」「反向描线」与左右湾按钮提供单手操作。辅助描线按时间在倾斜画布上逐点求交，使用相同的覆盖率、偏差与连续性判定。可暂停，失焦、断连与切景时取消手上未完成的笔触。

### 退出与保存

从头显应用库打开游戏。暂停后点「继续」恢复。「自由画」退出挑战，收起面板只隐藏菜单。应用会拦截返回键，需要结束应用时请在头显系统界面退出。具体退出按钮以系统版本为准。

「借火入画」使用一个本地存档，包含画布笔迹坐标、压力、挑战进度和归湾结果。空中自由笔和未完成的湿笔不会存入画作。「再画一幅」会替换这个存档。同机请用同签名、兼容版本原位升级并保留应用数据。清除数据或卸载会丢失本机存档。

应用将画作文件 `studio.xml` 和写入时的临时备份 `studio.xml.bak` 都排除在系统云端备份之外。系统支持设备间迁移时，换机只迁移正式画作文件 `studio.xml`。是否迁移成功取决于设备、系统和版本兼容性，换机后请先检查画作，再处理旧设备。

### 两幅画卷

- 雪原保留蓝斗篷旅人、提灯、雪脊、峡湾和三层极光。近松有起伏的枝脊和分叉，木屋里可以近看火光下的木纹、铜边、亚麻和颜料。
- 秋林有林径、苔石、清溪和拱桥。水面、漂叶、绕桩流纹共用倾斜水面方程。
- 两幅画共用 192 槽空中画笔，快挥按距离插值，清笔只加速已有笔触消退。壁炉、溪水与鸟声按实际头部位置和朝向做双声道方位混音。

## 实机画面

下列图片是早期版本的头显截图，保留作构图参考。静置头显的合成画面、地标跳转和辅助描线可用于检查场景与流程，不能验证真人佩戴时的双眼观感、手柄命中手感或当前版本的提交帧率。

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
| **左 / 右握把** | 冲刺（Sprint） | 步频加快，与扳机分开控制 |
| **右摇杆 左右** | **30° 舒适瞬转**（默认防眩晕）/ **平滑转向**（HUD 切换） | 围绕实时头显水平位置旋转 + 右手清脆轻震 |
| **右摇杆 上下** | 无级调节 **退后赏画距离（`0m ↔ 5.3m ↔ 11.5m`）** | 木屋室内自动限制相机不穿墙 |
| **右扳机 / 挥动** | **空中 3D 厚涂油画挥笔 + 场景诗意奇景**（HUD 射线自动隔离） | Aurora 极光幕涟漪与提灯暖晕；Autumn 卷起金秋落叶与 180 颗金色花粉旋涡 |
| **左扳机** | 纯氛围静赏（提灯暖光 / 秋日微风）；**双击（≤0.38s）**消融全部空中笔触 | 柔和光尘消融 + 左手轻震 |
| **右 `A` 键** | 跳跃 | 柔和抛物线重力 + 跳跃风声 + 起跳 / 落地触觉反馈 |
| **左 `X` 键** | 轮换精选地标机位 | Aurora（雪脊 / 木屋 / 壁炉 / 画架 / 双峰）<br>Autumn（林径 / 清溪木桥 / 阳光空地 / 密林光柱 / 红枫幽径） |
| **右 `B` 键** | **短按**：切换第一人称 ↔ 5.3m 退后赏画<br>**长按（0.55s）**：切换 Aurora ↔ Autumn wood | 长按 0.24s 轻触预告，0.55s 双手脉冲确认 + 切画钟声 |
| **左 `Y` 键** | 漫游时显示或隐藏画室面板 | 无手柄时保留「展开画室」小按钮，暂停时面板保持展开，点「继续」即可恢复 |
| **按压左 / 右摇杆** | 智能复位站位与朝向并重新居中 | 双手确认震动 |

## 构建与验证

应用包名为 `com.riba2534.oilpaint3d`，版本 `2.0.0`，版本号 `20000`。使用 JDK 21、Android SDK 35 和 PICO Spatial SDK 6.3.4。

```bash
cd OilPaint3D
nice -n 10 ./gradlew --max-workers=2 --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
nice -n 10 ./gradlew --max-workers=2 --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

- `:app:preBuild` 依赖 `:baker:bake`。构建机使用同一份 Kotlin 算法生成图集、地形与阴影、静态网格分块、地表底色和静态极光亮度层，输出到 `baker/build/generated/assets`。文件块带 CRC32 校验。读取失败时由本机算法重建对应内容。变更生成器后可用 `./gradlew :baker:bake --rerun-tasks` 强制重建。
- 雪原在启动时加载，秋林首次进入时加载，同一进程重访复用已挂载的场景。两眼共享网格与细节层次。天空保留动态光丝、星光和流星，静态光幕并入天穹纹理。
- 仅调试包输出下述诊断。`OilPaintScene` 记录读取、准备和挂载时间。`OilPaint3D` 的 `cached` 区分首次构建与进程内复用。`OilFrames` 以单调时钟记录更新间隔（微秒）、累计动态顶点写入字节数及失败次数。它衡量应用更新，与头显运行时刷新率、实际提交帧率分开解读。
- 调试包的 `OilBatch` 与同一窗口的 `OilFrames.dtUs` 按下标对应。`first + i` 是第 i 段间隔起点的动态更新编号，`renderUs` 是该次场景、画室和特效更新的墙钟耗时（微秒），`bytes` 是动态顶点写入量。比较壁炉和画架时保持画作、面板显隐和自由笔数一致。
- 调试包的 `OilRays` 每四个数依次为动态更新编号、生成光丝并写入顶点数组、按窗口可见量整理数组、提交网格的耗时。后三项单位为微秒。按编号匹配 `OilBatch.first + i`，跨日志窗口时也按编号对齐。提交含缓冲区复制和 SDK 调用，不能用作 GPU 耗时。
- 仅调试包输出 `OilPaintInput` 手柄诊断、漫游坐标、画笔方向与压力及引流方向。正式包的应用日志仅保留去敏的场景、音频和网格错误，不记录手柄与位姿、画作、成绩、进度、地标和批次性能。
- 调试包在 `app/build/outputs/apk/debug/app-debug.apk`，未签名正式包在 `app/build/outputs/apk/release/app-release-unsigned.apk`。由仓库集成流程签名。

## 代码与素材来源

本应用改编了 Patch 的 [Oil paint](https://patch.gg/blendi/oil-paint) 部分程序化画法和场景代码。核对版本为 [上游仓库](https://git.patch.gg/blendi/oil-paint.git) 的 `804c65fa3a6c6fcdc732ed1bde450fd140cfb4e9`。上游代码版权为 Copyright (c) 2026 Patch，采用 MIT 许可。原作程序绘制的美术按[来源说明](https://patch.gg/blendi/oil-paint/files/LICENCE-NOTES.md)采用 CC0 1.0。

- `oil/Noise.kt` 与 `oil/OilColor.kt` 包含对随机数、噪声、着色哈希、雾色和光照算法的移植。地形、场景布局、笔触及配色的对应路径见 [随包声明](app/src/main/assets/THIRD_PARTY_NOTICES.txt)。
- [MIT 全文](app/src/main/assets/licenses/Patch-MIT.txt) 和 [CC0 1.0 全文](app/src/main/assets/licenses/CC0-1.0.txt) 随应用交付。未打包上游网页、截图、人物模型、动画、three.js 或 Rapier。
- 本应用的 15 个音频由 [tools/gen_audio.py](tools/gen_audio.py) 合成。启动图标来自仓内 [oil-paint-3d.png](../assets/logos/oil-paint-3d.png)，采用单层原图及对应的距离场资源。
