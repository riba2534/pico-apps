# 赤龍 · Crimson Loong (PICO Space Pro Full-Immersion 3D Experience)

- **Package**: `com.riba2534.crimsonloong`
- **Target Device**: PICO Space Pro (`StageStyle.Full`, PICO Spatial SDK 6.3.4, 4160×2176, 90Hz display target)

## 工程结构

- 场景资源由 `tools/forge.py` 和 `core/ProceduralWonderTextures.kt` 生成。重建、像素比对和安装包校验命令见 [README.md](README.md)。运行时按 `WorldSceneBuilder`、`PbrMaterialFactory` 和 `ScoreAudio` 的路径加载。
- `core/DragonChoreography.kt` 插值每秒 15 个姿态样本，复用当帧脊线。`DynamicDragonRenderer` 上传动态顶点，头部与四肢使用独立变换。`Grove` 从同一变换派生树冠和树干，近远档按头部中心统一选择。
- `VrCameraRig` 维护舞台和世界之间的映射。观众的物理侧移与下蹲会改变世界中的眼位。双眼共享几何和细节档。手柄射线、音效、飞行、龙珠和近眼安全距离使用同一映射。
- `CrimsonController` 在场景线程消费面板动作与手柄快照，先更新头位和龙珠，再施法。`PearlTrial` 以影片时间判定三拍，`VfxSystem` 表现交点和龙珠结局。章节、机位、转向、触觉与双手柄按键表见应用说明。

## 验收

- 先运行应用目录的调试与发布单测、静态检查、构建和资源校验。发布包保留未签名输出。
- 真机遵守本轮设备排他和温控安排。检查「近观龙首」4 秒、「云巅观战」64.5 秒、「山谷全景」72 秒，分别暂停并收起主面板。性能单测固定山谷、面板开、1 倍速、48–78 秒，独立记录原始更新间隔、运行时与实际提交口径。
- 实戴检查侧移、下蹲、双目舒适度、近眼避让、双手时机、声像与触觉。分别验证托珠蓄力、长按不连发、面板点击抑制、掉线、重新连接、暂停、重试、跳章清理、四种结局及退出后恢复观影。
