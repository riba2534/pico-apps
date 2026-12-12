<p align="center">
  <img src="../assets/logos/star-drift.png" alt="StarDrift Logo" width="120" />
</p>

<h1 align="center">StarDrift 星轨漂移</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的全程序化原创 3D 星际霓虹卡丁车竞速游戏</strong>
  <br />
  漂移三档集气小喷 · 氮气加速 · 追尾、座舱与沙盘视角 · 双摇杆与虚拟方向盘体感操控
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases/download/v2.0.0/StarDrift-v2.0.0-release.apk"><img src="https://img.shields.io/badge/Download-StarDrift%20APK-9333EA?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 第一次上赛道

从应用库打开游戏，等「星轨漂移」标题页的四个入口出现。驾驶默认用追尾视角和摇杆转向，建议先选 **首弯练习（X）**。右扳机加速，超过 43.2 km/h 后等待右弯提示。向右推任意摇杆四成以上，同时捏住任一侧面握把。第一格亮起时松开握把，车尾会喷出短焰。练习有转向辅助，跑过起点后 165 米或满 30 秒结算。结算后按 A 或点「再来一局」可以重练。

- **三圈正赛（A）** 有三名电脑对手。环站赛道长约 813.812 米，沿线有四条加速带。电脑车会为靠近的玩家留出一条通过路线，仍可能发生碰撞。
- **模拟驾驶回放** 在标题面板启动。四辆车从固定发车位出发，按每秒 90 步的相同驾驶逻辑重跑三圈。第一圈 225 至 485 米自动切换座舱，按 B 后改为手动切换。回放不读取玩家驾驶数据，不写入纪录。
- **静态车库** 从侧后方查看自车，按 B 切到俯看方向盘和仪表的固定机位，按 A 返回。驾驶中的座舱保持水平，可自行低头看仪表。
- **个人最佳圈** 仅记录正赛，第一次过线才开始单圈计时。每圈按等距离分三段，经过计时点会显示分段和相对个人纪录的差值。下一圈起可见青色幽灵车，接近时隐藏，不参与碰撞。纪录按路线版本保存在本机。单圈最多保存 18,000 个轨迹采样点，超长圈仍显示本局计时。

## 操控

| 手柄 | 驾驶中 |
| --- | --- |
| 右扳机 / 左扳机 | 加速 / 刹车，停稳后继续按左扳机倒车。倒车时松开左扳机并给油可恢复前进 |
| 任一摇杆左右 | 横向幅度更大的一侧转向。右摇杆主要上下推动时只调追尾距离 |
| 任一侧面握把 | 按住漂移集气，亮格后松开小喷。撞墙会中断漂移和加速 |
| A / X | 消耗一瓶氮气，最多存两瓶 |
| B | 追尾、座舱、沙盘循环切换。前两种使用相同物理尺度，保留自然头部移动 |
| Y | 切换双手方向盘模式，右手放低向右转。双手均有跟踪时生效 |
| 按下右摇杆 | 以当前头位和水平方向重新居中 |
| 按下左摇杆 | 暂停或继续。暂停时 A 继续、X 重开、B 返回标题 |

集气有效时长超过 0.7、1.6、2.6 秒时依次点亮冰蓝、金色和紫色三格，伴随火花、声音及震动。向漂移方向继续打轮能更快积气。失焦、已连接手柄失联或更新间隔超过 0.5 秒会暂停驾驶。暂停会取消当前漂移和未释放的集气，保留已触发的小喷和氮气。恢复时先松开按键并让摇杆回中，再继续比赛。

## 退出与存档

游戏会接管系统返回键，用于保留 B、Y 的手柄操作。暂停后按 B 回到标题，退出应用请使用头显的系统界面。未跑完的比赛不会在下次启动时续跑。

正赛刷新最佳圈时，应用在本机私有存储 `lap_records` 中按路线版本（当前为 `orbit-2`）保存圈速、三段用时和幽灵车的赛道轨迹。换路线不会清除旧键。模拟驾驶与首弯练习不覆盖纪录。同机升级请保留应用数据，使用同包名、兼容签名、版本号不降低的安装包。若覆盖失败，先停下核对，不要卸载或清除数据。

应用通过新旧两套 Android 备份规则将该存档排除在云备份之外，允许系统支持的设备间直接迁移。能否迁移和恢复取决于系统、设备与存档版本。规则不追溯删除系统此前可能保存的副本。

## 构建和验证

包名 `com.riba2534.stardrift`，版本 `2.0.0`，版本号 `20000`。需要 JDK 21、Android SDK 35 与 PICO Spatial SDK 6.3.4。

```bash
cd StarDrift
./gradlew --max-workers=2 :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

Debug 调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。本项目默认构建的 Release 包未签名，正式分发通过仓库统一流程签名。升级需保持包名和签名一致。

`RaceRegressionTest` 会验证赛道内外边界、护栏净距、轮胎接地、倒车与加速上限、首弯三档练习、四车三圈、分段计时、轨迹读写、断连和卡帧。复核模拟回放可从标题启动，观察第一圈约第 5 秒的右弯和约第 29 秒的连续末弯。

仅 Debug 采集逐次场景更新的原始间隔（`StarDriftInput` 的 `ns`，单位纳秒），并在诊断日志内记录转向、车速、赛道位置、进度、名次等。分享调试日志前请检查内容。Release 保留必要的音频和仪表故障提示，使用固定文本，不记录上述驾驶诊断。验收启动时应确认加载层消失、标题和可操作按钮同屏可见。

`DriftPauseTest` 覆盖三档漂移期间的暂停、失焦、断连、卡帧和恢复，以及正常松握只奖励一次。仪表以 12 Hz 为刷新目标，使用同一份比赛快照。游戏启动时用系统字体生成一张图集，倒数和行驶时只更新一份顶点缓冲区，重复快照跳过写入。图集或网格不可用时回到原有的分行面板。菜单、暂停、车库和结算沿用原有交互。

调试包冷启动的字符串参数 `stardrift_hud` 默认值为 `atlas`，另有 `rows` 分行、`original` 整体和 `frozen` 模拟驾驶时固定文字三种诊断对照。`stardrift_frame` 默认值为 `natural`。模拟驾驶可显式指定 `inspect`，以初始眼点为中心旋转场景供取景，或指定 `centered`，将检视视线上抬约 6°，让仪表和车体一起入镜。两种取景均保留原有的追尾与座舱切换。计时用自然机位，诊断对照与取景结果单独记录。正式包不读取上述参数。

调试日志的 `marks` 与 `writes` 各字符按 32 进制解码，逐项对应同位置的原始回调间隔 `ns`。`marks` 低五位依次表示仪表定时刷新或阶段变化、更新音频、更新加速带材质、写入引擎音调和音量。`writes` 低四位依次表示成功更新网格、上次回调以来发生过仪表附件绘制、回退面板、对照面板发布状态。绘制和发布可能在不同回调发生。这些记录无法测得双眼提交次数或应用帧率。

## 结构与资源来源

- `game/` 是不依赖头显的 Kotlin 逻辑。赛道由闭合向心 Catmull–Rom 样条按弧长重采样。驾驶与电脑车查标量曲率，各车每帧只构造一次完整位姿。悬挂沿车身上轴与实际路面三角形求交。
- `render/` 运行时生成车体、轮毂、赛道、弯道标牌、环站、星空及材质。车漆、轮胎、金属共用粗糙度和金属度图集。路面用多级渐远纹理和三线性过滤。
- `GameController.kt` 和 `content/HomeStage.kt` 处理手柄、镜头、仪表、比赛、音效与生命周期。`audio/SpatialEngines.kt` 在各车尾部挂载空间声源。
- `tools/gen_audio.py` 使用固定种子和 NumPy 合成 `app/src/main/assets/audio/` 下全部 13 个 WAV 文件。用 uv 运行生成器，将一个空目录作为首个参数传入，即可在该目录重新生成音频并与原件对比。
- 启动图使用本仓库已有的 [星轨漂移标志](../assets/logos/star-drift.png)，由 PICO 项目图标工具生成单层贴图、距离场与回退图。游戏代码、原创音频和图像按[仓库 MIT 许可](../LICENSE)分发。PICO 与 Android 运行库遵循各自许可。

## 实机画面

来自静置的 PICO Space Pro，使用 2.0 开发版的模拟驾驶回放和居中取景，无真人佩戴。计时另用自然机位，见[开发版更新间隔](../README.md#开发版更新间隔)。

<p align="center">
  <img src="../assets/screenshots/star-drift/race-start.png" alt="星空赛道起跑" width="820" />
  <br />
  <sub>发车时从追尾视角看赛道和图集仪表。</sub>
</p>

<p align="center">
  <img src="../assets/screenshots/star-drift/corner-flare.png" alt="入弯时的车尾火焰" width="820" />
  <br />
  <sub>赛车入弯，车尾亮起火焰。</sub>
</p>
