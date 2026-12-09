# AbyssalGarden — PICO Space Pro 全沉浸深海生物发光 3D 应用

将 WebGPU 体验 [Abyssal Garden](https://noniv.github.io/abyssal-garden/) 全面升维重构为 PICO Space Pro（4160×2176、Full Stage、Spatial SDK 6.3.4）的超高清深海生物发光沉浸世界：融合 **28 米巡游深海幽灵巨鲸（Abyssal Leviathan）**、**7 处金青色热液荧光喷口与神秘沉船舱光**、**潘多拉式动态发光菌丝岩脉**、**凑近 10cm 亦纤毫毕现的微距海底生态与零悬空地基**、**眼前 0.5–4m 强视差悬浮微光与丁达尔光尘**、完整的 **6DoF 双手柄生物发光探灯与声呐生态共鸣** 以及 **24 kHz 立体声空间声景与线性马达触觉编排**。

## 核心架构

| 层级 | 路径 | 职责 |
|---|---|---|
| 资产与材质生成管线 | `tools/gen_abyssal.cpp`, `tools/build_shaders.py`, `shader-project/` | C++20 多线程离线生成 **4 张线性高清程序化纹理**（`detail_2048.png` 法线/裂缝细节、`leviathan_2048.png` 巨鲸神经流光皮肤、`caustics_1024.png` 双相位焦散/水面坡度、`ground_map_512.png` 海底分布图，均采用 PNG Sub 滤波无损压缩）、256×60×256 精确 3D 峡谷 SDF 地形与全部 **36 份 `ABYM` 二进制网格**（含 5/9 点三线性 `sampleFootprint` 陡坡深埋根基算法，彻底消灭底座悬空）；经 `pico-cli editor pack` 将 **8 套**自定义 GLSL ShaderGraph 材质零报错打包至 `app/src/main/assets/abyssal.bundle`（0 新增 PSO） |
| 领域与交互核心（纯 Kotlin，零 GC，100% JVM 可测） | `app/src/main/java/com/riba2534/abyssalgarden/garden/` | `Math3D.kt`、`CollisionField.kt`（3D 三线性 SDF 碰撞推离）、`Viewpoints.kt`（6 大奇观视角 + 生物特写轮换）、`TourSpline.kt`（60 秒弧长重参数化自动巡游）、`SwimPhysics.kt`（水阻、视线/左手指向 3D 游泳、Snap/Smooth 转向）、`MantaOrbit.kt`（6 只蝠鲼椭圆滑翔与声呐激励响应）、`LeviathanOrbit.kt`（28m 深海幽灵巨鲸 92 秒 6 节点闭环 Catmull-Rom 开放水域巡游轨迹，离线 SDF 验证 `maxSdf=-2.80m` 全程无穿模；含 7 处热液喷口坐标与零 GC 空间声像近距计算）、`ControllerInputModel.kt`、`HandTracker.kt`、`ControllerActionMapper.kt`、`SonarSystem.kt`（双波槽 16.5m/s 声呐扩展，支持水母群 / 蝠鲼 / 深海巨鲸三重延迟共振与全身流光激励）、`HapticChoreographer.kt` |
| 程序化空间水下声景 | `app/src/main/java/com/riba2534/abyssalgarden/audio/` | `AbyssalSoundSynthesizer.kt`（24 kHz 立体声零 GC 实时合成：暗涌、深度滤波、冲刺水流、D 大九和弦、洞穴混响、五声铃音、4 声部潜浮气泡、远方鲸歌 + 声呐谐音、生物回声、冲刺瞬态、岩壁轻触 + **三大空间近距声层**：巨鲸尾鳍低频水压与 4 次谐波声呐回应鲸歌、热液喷口矿物嘶鸣与 4 声部高频热泡噼啪声、近距水母玻璃铃音微颤）+ `AbyssalAudioEngine.kt` |
| 3D 渲染与着色器同步 | `app/src/main/java/com/riba2534/abyssalgarden/render/` | `BinaryMeshLoader.kt`、`InteractMeshFactory.kt`、`AbyssalMaterials.kt`（8 套 GLSL `ShaderGraphMaterial` + 4 张线性纹理 + 复用 `AbyssalCreature` 构建巨鲸实体/叠加光晕双材质）、`SceneBuilder.kt`（异步分帧构建 **47 个 ECS 实体**，支持 `High / Medium / Low` 三档精细裁剪）、`SceneUpdater.kt`（每帧同步 HMD 锚点、6 蝠鲼、28m 巨鲸、双手 6DoF 微光/探灯、池化声呐波环与 `rootRot.w` 着色器 LOD） |
| VR 编排、防退出与空间界面 | `platform/LaunchActivity.kt`, `AbyssalController.kt`, `content/HomeStage.kt`, `content/AbyssalPanels.kt` | `LaunchActivity` 注册 SDK 6.3.4 `OnBackInvokedCallback`、`HomeStage` 双重防退出与空间重居中、`AbyssalController` 指令队列线程隔离 + 声呐巨鲸流光回应 + 零 GC 三路空间音频近距驱动、`MenuPanel`/`HudDockPanel` 高对比度中文界面与手柄状态指示 |

## 8 套自定义 GLSL ShaderGraph 材质（`app/src/main/assets/abyssal.bundle`）

1. `AbyssalSolid`：12 种材质编码（`mat=0..11`）覆盖地形峡谷、鲸尾雕像、沉船木板/琥珀与幽蓝船舱灯笼/悬垂断裂缆绳、多孔圆润巨型海绵、双壁柔边管状/分枝珊瑚、热液荧光喷口烟囱、海底荧光菌簇、螺旋羽管虫、虹彩珍珠贝壳与海葵肉质吸盘底座；新增 **潘多拉式动态发光菌丝岩脉**（0 额外纹理采样，响应双手微光与声呐波纹）、沉船船舱微光漫射、海绵/珊瑚顶缘荧光纤毛轮廓，并按 `rootRot.w` 实现 `Low` 档着色器纹理采样降载（峰值采样 23→12）。
2. `AbyssalFlora`：11 种生态类型（`ty=0..10`）覆盖高细分 5 棱圆柱茎干 + V 形叶脉柔韧 S 形卷曲巨型海带（含次表面叶脉透光与叶缘晶莹发光露珠）、洋红海草、5 段弯曲海葵、精细**扇形蕾丝海扇（Lace Sea Fans）**及附生于沉船的飘荡发光海带；顶点由根至梢行波柔韧摇曳，支持声呐径向水压共振。
3. `AbyssalCreature`：单套着色器支持 4 态复用（0 新增 PSO）：12 群 1,440 条趋光鱼群、6 只拍翼蝠鲼、**28 米深海幽灵巨鲸实体**（`OPAQUE` 绑定 `leviathan_2048.png`，哺乳动物纵波尾鳍推进 + 声呐抵达时从头至尾级联爆发的星图神经流光）与 **巨鲸空灵光晕子实体**（`ADD` 叠加，中/高档启用）。
4. `AbyssalJelly`：38 只水母按 23 只近景英雄（常驻）+ 15 只远景（中/高档）分层；升级 36×18 高细分伞盖、垂坠褶皱蕾丝裙边（velarium）、四叶草马蹄形发光性腺微粒、双褶螺旋口腕及 12 条十字交叉串珠发光触须。
5. `AbyssalWater`：按 `rootRot.w` 分级波浪倍频 + 升级 **斯涅尔之窗（Snell's Window）** 临界折射环 RGB 色散彩虹边缘、波峰晶莹高光闪点与柔和银青光晕。
6. `AbyssalSky`：360° 深海体积水体穹顶（严格保持 `depthWrite=true` 满足 PICO Full Stage 规范）。
7. `AbyssalFx`：60 道 12 环柔和边缘羽化且纵向呼吸起伏的斜射丁达尔光束（`ADD`）、7 处热液喷口升腾金青色矿物光幕（`ADD`）、常规+热液高频虹彩上升微泡（`TRANSPARENT`）、海带亮点、**眼前 0.5–4m 强双目视差旋转悬浮发光浮游星点**（`ADD`）、**穿过光束时闪耀的丁达尔微尘**（`ADD`，高档启用）与 1,800 颗冲刺流线海洋雪。
8. `AbyssalInteract`：双手 2.2cm 生物发光指尖核 + 伴随拖尾夜光微粒 + 左手指向微芒 + 22m 丝绸体积探灯光锥 + 2 个池化薄纱菲涅耳声呐涟漪球壳。

## 画质档位性能护栏（High / Medium / Low）

- **High（默认，47 实体）**：全量微距生态、全部 38 只精修水母、巨鲸空灵光晕、热液光幕、近场 0.5–4m 浮游星点、丁达尔光尘与额外加密海带林，全特效满开。
- **Medium（45 实体）**：隐藏高密附加海带（`KelpForestExtra`）与丁达尔微尘（`TyndallDust`），保留巨鲸+光晕、热液喷口+光幕、全部 38 只水母、微距生态与近场浮游微光。
- **Low（36 实体）**：仅保留核心英雄层（含 28m 巨鲸实体、7 处热液喷口、核心微距生态、23 只英雄水母、核心珊瑚与海带），同时通过 `rootRot.w` 将 `AbyssalSolid` 降为单次贴图细节并降低 `AbyssalWater` 波浪倍频，确保极端场景同样流畅轻快。

## VR 双手柄全键位与沉浸互动

| 按键 | 菜单态（MENU） | 潜游态（DIVING） | 长按（`>0.45s`） / 说明 |
|---|---|---|---|
| **左摇杆** | 静止 | **3D 自由游动**（前后推进 / 左右平移） | 2D 径向死区 + 幂函数精细曲线；支持「视线朝向 / 左手指向」切换 |
| **右摇杆 左右** | 静止 | **舒适水平转向**（默认 **分段 30° 防晕**，可切 **平滑**） | 主轴隔离防垂直误漂；分段转向附清脆罗盘微震 |
| **右摇杆 上下** | 静止 | **轻柔上浮 / 下潜** | 上浮触发清脆高频气泡声与右手微震；下潜触发低沉气泡声与左手微震 |
| **左 / 右扳机** | 点击空间 UI | **发射对应手深海生物声呐脉冲** | 指向可见 HUD 时自动让位给 UI 点击；潜游中长按（`>0.30s`）**聚焦 22m 深海强光探灯** |
| **左 / 右握把** | — | **水流推进冲刺加速**（`7 → 22 m/s` 模拟推进） | 启动触发水流推力声、海洋雪流线拉长与持握手持续流体脉动震动 |
| **右 `A` 键** | **进入深海 / 继续潜游** | **一键发射深海生物发光声呐脉冲** | 单手随时盲操触发，绝不与 HUD 射线冲突 |
| **左 `X` 键** | **开启 60s 自动巡游** | **短按：顺序轮换 6 大奇观视角 + 生物特写** | **长按**：开启 / 关闭 60 秒深海全景自动巡游 |
| **右 `B` 键** | 已潜入过则 **继续潜游** | **一键隐藏 / 显示低位 HUD 与键位提示卡** | `LaunchActivity` `OnBackInvokedCallback` + `BackHandler` 双重防退出与 120ms 兜底 |
| **左 `Y` 键** | 已潜入过则 **返回潜游** | **短按：打开 / 关闭主菜单**（自动面向当前朝向） | **长按**：静音 / 开启程序化水下声景 |
| **按压左摇杆 (`L3`)** | 重置居中 | **短按：重置朝向与居中** | **长按**：切换游动导向（视线朝向 ↔ 左手指向） |
| **按压右摇杆 (`R3`)** | 重置居中 | **短按：重置朝向与居中** | **长按**：打开 / 关闭主菜单（不受系统 Back 影响的硬件逃生口） |

## 构建、单测与插机后真机验收步骤

```bash
export JAVA_HOME=~/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home

# 1. 运行全量 JVM 单元测试（31 项）
./gradlew :app:testDebugUnitTest --no-daemon

# 2. 运行 Android Lint 检查（要求 0 errors）
./gradlew :app:lintDebug --no-daemon

# 3. 构建最新 Debug APK（产出 app/build/outputs/apk/debug/app-debug.apk）
./gradlew :app:assembleDebug --no-daemon

# 4. （可选）离线重新生成全部 ABYM 网格与 4 张高清 PNG 纹理
clang++ -O3 -std=c++20 -pthread tools/gen_abyssal.cpp -lz -o /tmp/gen_abyssal && /tmp/gen_abyssal app/src/main/assets/abyssal

# 5. （可选）重编译 8 套自定义 GLSL ShaderGraph Bundle（需 pico-cli）
python3 tools/build_shaders.py
```

### 插上 PICO Space Pro 后的重点观赏点与真机验收清单

1. **安装与冷启动核验**：安装最新 `app-debug.apk` 后查看 `AbyssalGarden` / `AbyssalInput` 日志：确认 8 套 ShaderGraph 与 4 张纹理（含 `leviathan_2048.png`）0 报错加载、47 实体就绪、`Anchored real HMD` 锚定真实眼高、帧率稳健。
2. **第一眼奇观——抬头望见 28m 深海幽灵巨鲸（VP1 鲸尾圣殿 / VP2 沉船峡谷 / VP5 悬浮石阵）**：
   - 在 VP1 抬头仰望光束，观赏 28 米深海发光巨鲸携星图神经纹路与柔和空灵光晕从头顶缓缓游过，细听低频尾鳍水压与巡游鲸歌；
   - 扣动扳机或按 `A` 朝头顶发射声呐：确认波纹抵达巨鲸时触发「**声呐共振 · 深海幽灵巨鲸流光回应**」Toast、从头至尾级联流光暴涨、深沉立体声 4 次谐波鲸歌回荡且手柄反馈延迟二次微震。
3. **沉船神秘故事感与热液荧光喷口（VP2 沉船峡谷 / VP6 幽紫暮光洞窟）**：
   - 游近古老沉船，观赏船舱破口与船尾舱室透出的琥珀/幽蓝微光、悬垂摇曳的断裂缆绳与附生荧光海带；
   - 贴近沉船右前方及洞窟裂隙中的热液喷口：确认金青色矿物光幕摇曳升腾、高频虹彩热泡成串喷涌，且凑近时立体声耳畔响起矿物嘶鸣与清脆冒泡噼啪声。
4. **4K VR 凑近 10cm 微距质感与零悬空核验（VP3 海带穹顶 / VP4 珊瑚峡谷 / 生物特写）**：
   - 游入海带林近看 5 棱圆柱茎干、柔韧 S 形卷曲叶片、次表面透光叶脉与叶缘晶莹发光露珠；
   - 低头俯视陡坡与海底近景：确认管状珊瑚柔润厚口与荧光纤毛、圆润多孔海绵、扇形蕾丝海扇、发光海底菌簇、螺旋羽管虫、虹彩珍珠贝壳与潘多拉岩缝荧光菌丝脉络均牢牢扎根海床（零底座悬空）；
   - 切换至生物特写，凑近观察水母垂坠蕾丝裙边、四叶草发光性腺与十字串珠触须，同时聆听近距水母玻璃微光铃音。
5. **近场立体视差、斯涅尔之窗与画质档位**：
   - 轻轻左右晃头，感受眼前 0.5–4m 旋转发光浮游微光与丁达尔光束中浮动的细微光尘带来的水体包裹感；
   - 抬头直视海面，检验斯涅尔之窗临界折射环的细腻 RGB 色散与晶莹波峰高光；
   - 在菜单中切换 `High / Medium / Low` 档位验证显隐裁剪平滑生效且帧率响应正常，并复验全部双柄交互与防退出逻辑无回归。
