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
  <a href="https://github.com/riba2534/pico-apps/releases"><img src="https://img.shields.io/badge/Download-StarDrift%20APK-9333EA?style=for-the-badge" alt="Download APK" /></a>
  <img src="https://img.shields.io/badge/Stage-Full%20Immersive-6366F1?style=for-the-badge" alt="Full Stage" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-00A8E8?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <a href="../README.md"><img src="https://img.shields.io/badge/Back-pico--apps-1E293B?style=for-the-badge" alt="Back to pico-apps" /></a>
</p>

---

## 第一次上赛道

推荐先选 **首弯练习（X）**。右扳机加速，超过 43.2 km/h 后等待右弯提示。向右推任意摇杆四成以上，同时捏住任一侧面握把。第一格亮起时松开握把，车尾会喷出短焰。练习有转向辅助，跑过起点后 165 米或满 30 秒结算。按 A 可以重练。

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

## 构建和验证

包名 `com.riba2534.stardrift`，版本 `2.0.0`，版本号 `20000`。需要 JDK 21、Android SDK 35 与 PICO Spatial SDK 6.3.4。

```bash
cd StarDrift
./gradlew --max-workers=2 :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

Debug 调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。本项目默认构建的 Release 包未签名，正式分发通过仓库统一流程签名。升级需保持包名和签名一致。

`RaceRegressionTest` 会验证赛道内外边界、护栏净距、轮胎接地、倒车与加速上限、首弯三档练习、四车三圈、分段计时、轨迹读写、断连和卡帧。复核模拟回放可从标题启动，观察第一圈约第 5 秒的右弯和约第 29 秒的连续末弯。`StarDriftInput` 日志的 `ns` 列出每次场景更新的单调时钟原始间隔，单位纳秒。头显运行时帧率与逐眼画面提交需要单独测量。

`DriftPauseTest` 覆盖三档漂移期间的暂停、失焦、断连、卡帧和恢复，以及正常松握只奖励一次。仪表以原有的 12 Hz 目标频率在同一份比赛快照上按行更新。调试包冷启动可通过字符串参数 `stardrift_hud` 选择默认的 `rows` 分行更新、`original` 整体更新或 `frozen` 模拟驾驶时固定仪表文字。固定文字只用于定位更新耗时，不计入正常表现。调试日志 `marks` 每个字符对应同位置的 `ns`，按 32 进制读取，低五位依次表示刷新仪表、更新音频、更新加速带材质、写入引擎音调和写入音量。标记记录调用时机，无法据此判断画面实际提交时间。

## 结构与资源来源

- `game/` 是不依赖头显的 Kotlin 逻辑。赛道由闭合向心 Catmull–Rom 样条按弧长重采样。驾驶与电脑车查标量曲率，各车每帧只构造一次完整位姿。悬挂沿车身上轴与实际路面三角形求交。
- `render/` 运行时生成车体、轮毂、赛道、弯道标牌、环站、星空及材质。车漆、轮胎、金属共用粗糙度和金属度图集。路面用多级渐远纹理和三线性过滤。
- `GameController.kt` 和 `content/HomeStage.kt` 处理手柄、镜头、仪表、比赛、音效与生命周期。`audio/SpatialEngines.kt` 在各车尾部挂载空间声源。
- `tools/gen_audio.py` 使用固定种子和 NumPy 合成 `app/src/main/assets/audio/` 下全部 13 个 WAV 文件。安装 uv 后可用 `tools/gen_audio.py /tmp/stardrift-audio` 重新生成并对比。
- 启动图使用本仓库已有的 [星轨漂移标志](../assets/logos/star-drift.png)，由 PICO 项目图标工具生成单层贴图、距离场与回退图。游戏代码、原创音频和图像按[仓库 MIT 许可](../LICENSE)分发。PICO 与 Android 运行库遵循各自许可。

## 实机画面

<p align="center">
  <img src="../assets/screenshots/star-drift/track-preview.jpg" alt="星轨漂移首版赛道与星空" width="820" />
  <br />
  <sub>v1.0.0 的实机赛道预览</sub>
</p>
