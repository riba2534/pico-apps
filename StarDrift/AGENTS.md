# 星轨漂移 StarDrift

原创的全沉浸 3D 卡丁车竞速游戏（PICO Spatial SDK 6.3.4，stage 模板，Full 样式）。玩法属于漂移、集气、氮气这一类，名称、车辆、车手、赛道、美术和音乐全部原创，不复刻任何现有游戏的角色、赛道或画面。

## 现在能做什么
- 标题画面：整条赛道缩成沙盘在面前缓慢旋转，同时显示菜单面板（操作说明和开始按钮）。
- 比赛：3 圈，对手是 3 辆 AI 车。有倒计时、名次、计时、最快圈，结束后显示结算。
- 漂移按住时长分三档集气，松开触发小喷射；漂移同时给氮气槽充能，最多存 2 个氮气。
- 赛道上有 4 处加速带；撞墙会减速；车与车之间有碰撞。
- 视角：默认追尾（世界跟着车移动，地平线保持水平），按 B 切换成沙盘俯瞰。
- 两种转向：左摇杆，或方向盘模式（两只手柄像握方向盘一样转动，按两手连线的倾斜角计算转向）。
- 音效全部用 `tools/gen_audio.py` 合成：引擎声随车速变调、漂移声、集气提示、氮气、倒计时、过圈、终点、背景乐。
- 震动：集气升档、喷射、氮气、撞墙、倒计时都有不同震感；漂移时漂移方向那只手持续轻震。

## 手柄映射
| 键位 | 功能 |
|---|---|
| 右扳机 / 左扳机 | 油门 / 刹车、倒车 |
| 左摇杆 X | 转向 |
| 任一握把（按住） | 漂移 |
| A（右）/ X（左） | 氮气；标题和结算画面按 A 开始 |
| B（右） | 追尾 / 沙盘视角切换 |
| Y（左） | 方向盘模式开关 |
| 右摇杆上下 | 追尾镜头远近（世界缩放 0.2–1.0） |
| 按下任一摇杆 | 重新居中 |

左手 Y 和右手 B 在 Stage 里会被系统映射成返回键，`HomeStage` 用 `BackHandler` 吞掉了，否则按一下就可能退出游戏。

## 结构
| 文件 | 作用 |
|---|---|
| `game/` | 纯 Kotlin 游戏逻辑，不依赖 SDK，可以跑 JVM 单测。`Track` 是闭合 Catmull-Rom 赛道，按弧长采样；`Kart` 用“沿赛道距离 s + 横向偏移 d + 相对朝向”的赛道坐标系计算物理和漂移状态机；`KartAi` 是 AI；`Race` 是比赛状态机；`ChaseCamera` 算世界根节点的位姿 |
| `render/Geometry.kt`、`KartModel.kt` | 程序化网格（路面、护栏、拱门、加速带、水晶、星星、极光、赛车） |
| `render/Textures.kt` | 程序化纹理：特效图集、车漆图集、路面、天空、行星、光环。图集的行做了上下镜像，UV 的 V 方向约定反了也不影响取色 |
| `render/SceneBuilder.kt` | `suspend build()`：纹理和网格数据在 `Dispatchers.Default` 上生成，SDK 资源在主线程逐个创建，每步之间 `yield()`；日志标签 `StarDriftScene` 会打印各阶段耗时 |
| `GameController.kt` | `Game` 单例：读输入、推进比赛、更新实体位姿和特效、音效、震动、HUD 状态；`RaceSystem` 是每帧回调的 ECS System |
| `content/HomeStage.kt` | 启动手柄和头部追踪、注册 System、处理生命周期；挂 HUD 和菜单两块 Attachment 面板 |
| `audio/Sfx.kt` | 短音效用 SoundPool（引擎和漂移是可变调的循环），背景乐用 MediaPlayer |

场景分两个根节点：`skyRoot` 放在用户头部位置，只跟世界一起转、不平移（天空、星星、极光、行星）；`worldRoot` 负责平移、旋转、缩放，赛道和赛车都是它的子节点，用赛道坐标（米）。

## 性能预算
官方 Stage 建议：DrawCall ≤ 30，活跃实体 ≤ 60，动态光源 ≤ 3。同一种材质的几何体合并成一个网格（霓虹、柔光、加速带各一个）。目前约 22 个网格、4.4 万顶点，DrawCall 大约 25。

## 构建、测试、运行
```shell
export JAVA_HOME=~/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home
./gradlew :app:testDebugUnitTest          # GameLogicTest：赛道闭合、AI 跑完 3 圈、漂移三档、撞墙、氮气
./gradlew assembleDebug
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device <DEVICE_SERIAL>
pico-cli app launch com.riba2534.stardrift --device <DEVICE_SERIAL>
pico-cli log -n 3000 --device <DEVICE_SERIAL> | grep StarDriftScene   # 加载耗时
tools/gen_audio.py app/src/main/assets/audio                               # 重新生成音效
```

## 已知问题和下一步
- 比赛手感（追尾镜头距离、转向灵敏度、漂移难度、HUD 位置）还没有真人试玩反馈。
- 没做帧率实测（可以用 `pico-app-performance-check` 技能）。
- 屏幕休眠时加载会被拉长到十几秒，因为每次 `yield()` 都要等下一帧；戴着头显时约 1.7 秒。
- 可以继续加：更多赛道、道具、计时赛和最佳圈记录、车辆选择、启动图标。
