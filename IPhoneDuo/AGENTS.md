# iPhone Duo

面向 PICO Space Pro 的双屏折叠实体展品。工程使用 PICO Spatial SDK 6.3.4 Stage，包名 `com.riba2534.iphoneduo`。

## 官方参考

- [Apple 中国 iPhone Duo 产品页](https://www.apple.com.cn/iphone-duo/) 和 [技术规格](https://www.apple.com.cn/iphone-duo/specs/)。星光白、夜空色，折叠钛金属机身，前面超瓷晶面板 2，背面超瓷晶面板。
- 展开规格 164.6 × 117.8 × 5.2 mm，闭合规格 84.1 × 117.8 × 11.3 mm，重量 254 g。7.6 英寸内屏（1878 × 2670）与 5.4 英寸外屏（1398 × 2034），均支持灵动岛。AR 资源建模包含外屏前摄与内屏屏下摄像头区域的形状。
- 双 4800 万像素融合后摄、环形包边、闪光灯、后部麦克风、侧边触控 ID、音量键、相机控制、扬声器、USB‑C 及无实体 SIM 卡的 eSIM 外观依据官网。零件边缘及开孔沿用 AR 网格。[配件工程图](https://developer.apple.com/download/files/accessories/dimensional-drawings/iphone-duo.pdf) 标注相机台阶高于背板 3.64 mm、后摄玻璃高于背板 5.72 mm，外屏有效区域为 77.17 × 112.28 mm。
- [官网 AR 源文件（公开浏览）](https://www.apple.com.cn/105/media/us/iphone-duo/2026/9305e4b9-72d9-4c05-9381-b572adadd5e5/ar/iPhone_Duo_e-sim_Star-White_Variant.usdz) 同时包含 `Star_White`、`Night_Sky` 两个配色和 `Landscape`、`Closed` 两个姿态。原文件 SHA‑256 为 `5cab2ea636da0bc0b06c8abf4809843498f7c1d680042b4f95e383b5c6a718b2`。仓库内的展品网格、部分法线纹理与基础色来源于该资源，其余资源由本项目生成。项目交付到本地仓库和指定设备。

## 操作

- 扳机或握把对准手机抓住，移动或转动对应手柄，松开即固定。双手抓住后，移动双手中点拖动，相对旋转可转动展品，拉开或靠拢可在 1× 至 3× 之间缩放。
- 手部输入使用 SDK 捏合点与瞄准射线。打开「启用注视捏合」并授权后，也可注视模型再捏合。抓取时摇杆上下调开合，左手 X 复位，右手 A 收起或展开控制台。
- 控制台包含连续折角滑块及 0°、110°、180° 快捷姿态，四个固定特写、原尺寸复位、全部官方配色、VR 影棚与 MR 透视，以及原创锁屏、主屏、壁纸、息屏。内外屏在 32° 交接显示。

## 实现

| 文件 | 作用 |
| --- | --- |
| `model/Exhibit.kt` | 米制尺寸、刚性半机身和柔性屏幕接缝、状态、抓取/旋转/缩放数学 |
| `render/DuoScene.kt` | 后台解析官方几何及生成 2K 屏幕，主线程分批上传 ECS 资源，实时更新中缝的软屏网格 |
| `render/ScreenArt.kt` | 2048 × 1440 和 1440 × 2048 的原创显示内容 |
| `content/ExhibitController.kt` | 控制面板、追踪输入、折角阻尼、音效、震动和视角 |
| `tools/convert_apple_model.py` | 通过 OpenUSD 读取官方 AR 资源，将几何按实体与材质批次转换，并切分显示面供实时折叠 |
| `tools/create_studio_assets.py` | 离线生成柔光箱环境光与合成开合音效 |

`StageStyle` 在一个 Stage 的生命周期内固定。应用使用 `Mixed`，VR 显示写入深度缓冲区的不透明影棚，MR 隐藏影棚以显露系统透视，手机、控制台和布光持续存在。曝光与反射基于图像环境光和三盏方向光。闭合到展平之间的双半部运动和柔性屏幕曲率是拟合，运行时手感用同一套折角值驱动。

## 构建与验收

```sh
export JAVA_HOME="$HOME/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home"
./gradlew :app:testDebugUnitTest assembleDebug
uv run --script tools/convert_apple_model.py /tmp/one-step-iphoneduo/ref/official-white.usdz app/src/main/assets/duo
uv run --script tools/create_studio_assets.py
```

操作 USB 真机前先通过 `pico-cli device list` 获取设备序列号 `<DEVICE_SERIAL>`。截图使用 `pico-cli capture screenshot --spatial --size 2560x1440`。真机没有人佩戴时，紧靠每个动作和截图执行 `pico-cli adb shell cmd power wakeup --device <DEVICE_SERIAL>`，检查截图是否包含应用。日志标签为 `DuoScene` 和 `DuoExhibit`。

## 沉浸展厅与近距验收

- 控制台按佩戴视角投影两半手机的三维包围范围，再选择下方或两侧的安全位置。手机占满视野时控制台收为可恢复入口，视野无可用位置时暂时隐藏并随视野变化自动恢复；右手 A 可以恢复便捷机位。普通机位和倍率仍由原有控制项调整。
- 「双摄微距」「铰链微距」放大相应几何区域，保持物件在头显截屏可见距离内，缩放仍可调。展厅全景保留纵深，并展示橡木墙面和展台、石面地坪、金属脚座和架上柔光。切到 MR 时整组展厅几何退出。
- MR 的「放到桌面」仅在明确调用时请求空间数据权限。仅选择用户前方、尺寸合适的上向桌面，在桌面上方维持 1:1 展品与柔和接触阴影。权限未批准或无可用桌面时延续当前摆放，可继续手动抓取。
- 折痕玻璃在展平时使用统一粗糙度，弯折时通过连续粗糙度纹理拓宽中缝反射。屏幕背景使用连续渐变与有序抖动，锁屏与主屏为原创展示内容。可切换纹理显式持有至 Stage 关闭，防止 Spatial SDK 在切换后释放资源。
- 展品与控制台的交互验收均需在头显或 PICO Emulator 上核对画面与日志。
