# 星轨漂移 StarDrift

原创的全沉浸 3D 卡丁车竞速游戏（PICO Spatial SDK 6.3.4，stage 模板，Full 样式）。玩法属于漂移、集气、氮气这一类，名称、车辆、车手、赛道、美术和音乐全部原创，不复刻任何现有游戏的角色、赛道或画面。

## 开发说明

完整的操作表和模式入口见 [README](README.md)。运行时使用米、秒、弧度。车头朝局部 -Z，+Y 向上。追尾与座舱保持真实尺度，只有沙盘缩放世界。驾驶时右摇杆上下调整镜距，按下重新居中，按左摇杆暂停。B 与 Y 在 Stage 中也会映射为返回键，`LaunchActivity` 和 `HomeStage` 保留返回处理。

- `game/` 是纯 Kotlin。赛道按弧长重采样，`s` 是沿赛道距离，`d` 是横向偏移。`Race` 以 90 Hz 固定步长推进。更换路线时一并更新 `Track.ROUTE` 与全圈测试，按版本隔离本机最快圈与幽灵轨迹。
- `render/` 生成网格、纹理和材质，主线程建立 SDK 资源。`skyRoot` 跟随固定锚点，`worldRoot` 按镜头变换赛道和车辆。四只轮胎相对车根节点独立运动。接地计算与路面索引共用三角剖分。车身摆动独立于车轮。沿车尾方向缩放火焰时保持喷口固定。
- `GameController.kt` 将双手事件、失焦与场景更新连接到比赛、镜头、震动和声音。`content/HomeStage.kt` 使用两块附件面板，按实际像素布局。`audio/SpatialEngines.kt` 使用原生空间音源，`audio/Sfx.kt` 负责音乐、音效与引擎回退。
- 仅 Debug 记录网格量、加载时长、附件字体测量、引擎播放状态和 `StarDriftInput` 的场景更新间隔与驾驶信息。Release 保留固定文本故障提示。两版都在有效间隔后推进远车刷新计数，独立保存正赛最佳圈。修改存档名时同步核对两套备份规则和 `LapBackupTest`。严格区分场景回调、系统帧率和逐眼实际提交。模拟驾驶回放可以复核同一路线，佩戴舒适度需要真人验证。

## 本机构建与测试

使用 JDK 21、Android SDK 35 和 PICO Spatial SDK 6.3.4。在应用目录执行以下命令。

```shell
./gradlew --max-workers=2 :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
tools/gen_audio.py /tmp/stardrift-audio
```

构建保留未签名 Release，分发签名由仓库集成流程处理。真机操作遵循当前设备排他约定，在同一锁内完成设备确认、安装、启动、验证和清理。
