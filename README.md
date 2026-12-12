<p align="center">
  <img src="assets/logos/pico-apps-logo.png" alt="pico-apps Logo" width="140" />
</p>

<h1 align="center">pico-apps</h1>

<p align="center">
  <strong>面向 PICO Space Pro 的开源空间计算与全沉浸 3D 应用合集</strong>
  <br />
  十款全沉浸应用 · 一款混合现实展品 · 一个空间窗口示例
</p>

<p align="center">
  <a href="https://github.com/riba2534/pico-apps/releases"><img src="https://img.shields.io/github/v/release/riba2534/pico-apps?style=for-the-badge&color=0EA5E9" alt="GitHub Releases" /></a>
  <img src="https://img.shields.io/badge/PICO_OS-6.3%2B-00A8E8?style=for-the-badge" alt="PICO OS 6.3+" />
  <img src="https://img.shields.io/badge/Spatial_SDK-6.3.4-6366F1?style=for-the-badge" alt="Spatial SDK 6.3.4" />
  <img src="https://img.shields.io/badge/Kotlin-2.1-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 2.1" />
  <a href="https://github.com/riba2534/pico-apps"><img src="https://img.shields.io/github/stars/riba2534/pico-apps?style=for-the-badge&color=f5a623" alt="GitHub Stars" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-0F766E?style=for-the-badge" alt="MIT License" /></a>
</p>

<p align="center">
  <a href="#pico-apps-是什么">介绍</a> ·
  <a href="#应用一览">应用一览</a> ·
  <a href="#实机画面">实机画面</a> ·
  <a href="#开发版更新间隔">更新间隔</a> ·
  <a href="#快速安装到-pico-头显">快速安装</a> ·
  <a href="#从源码构建">源码构建</a> ·
  <a href="#仓库结构与版本发布">版本发布</a> ·
  <a href="#致谢版权与免责声明">致谢与声明</a>
</p>

---

## pico-apps 是什么

**pico-apps** 收录面向 **PICO Space Pro（PICO OS 6.3+）** 的原生空间应用，使用 PICO Spatial SDK 6.3.4 和 Kotlin。每个应用都是独立的 Gradle 工程。点击游戏名可查看完整键位、玩法和资源生成方法。

- **2.2.0** 新增潮汐乒乓、流光保龄球、星港鼓房和榫间奇境，版本码为 `20200`。四款游戏各自安装，无需先装旧版。
- **[雾港夜行 2.1.0](NeonHarbor/README.md)** 单独发布，版本码为 `20100`。从九里面馆出发，在雨夜的九里街寻找四座声标，也可以自由看街景、听电台。
- **2.0.0** 更新深海花园、赤龍、立体油画世界和星轨漂移，新增云巅过山车。五款游戏均以全沉浸场景运行，版本码为 `20000`。
- **[首版 v1.0.0](https://github.com/riba2534/pico-apps/releases/tag/v1.0.0)** 收录深海花园、赤龍、立体油画世界、星轨漂移及 IPhoneDuo、HelloPico，共六个调试包，版本码为 `10000`。后两款仍用首版。

## 应用一览

按应用选择发布页，每页只收录对应版本的安装包。点击下表中的应用名看玩法，点击文件名下载。各版的 `SHA256SUMS.txt` 同名，请与安装包一起按版本分目录存放。

- **潮汐乒乓、流光保龄球、星港鼓房和榫间奇境** 使用 [v2.2.0 发布页](https://github.com/riba2534/pico-apps/releases/tag/v2.2.0)和 [v2.2.0 校验清单](https://github.com/riba2534/pico-apps/releases/download/v2.2.0/SHA256SUMS.txt)。
- **雾港夜行** 单独发布，见 [2.1.0 发布页](https://github.com/riba2534/pico-apps/releases/tag/neon-harbor-v2.1.0)和[校验清单](https://github.com/riba2534/pico-apps/releases/download/neon-harbor-v2.1.0/SHA256SUMS.txt)。也可[从源码构建](NeonHarbor/README.md#从源码构建)。
- **深海花园、赤龍、立体油画世界、星轨漂移和云巅过山车** 使用 [v2.0.0 发布页](https://github.com/riba2534/pico-apps/releases/tag/v2.0.0)的签名安装包和 [v2.0.0 校验清单](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/SHA256SUMS.txt)。
- **IPhoneDuo 和 HelloPico** 仍用 [v1.0.0 发布页](https://github.com/riba2534/pico-apps/releases/tag/v1.0.0)的调试包和 [v1.0.0 校验清单](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/SHA256SUMS.txt)。

| 图标 | 应用与包名 | 从哪里开始 | 版本与分发文件 |
| :---: | --- | --- | --- |
| <img src="TidePong/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" width="44" alt="TidePong" /> | **[TidePong 潮汐乒乓](TidePong/README.md)**<br />`com.riba2534.tidepong` | 初次进入按 A 或 X 翻完教学或点「跳过」，在球馆页选好持拍手、校准拍面，再按 A 或 X 开局。坐着玩可选「坐姿辅助」。用「面板辅助」时，每拍点「左路」「中路」或「右路」，另有「暂停」。 | [TidePong-v2.2.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.2.0/TidePong-v2.2.0-release.apk) |
| <img src="LanternLanes/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" width="44" alt="LanternLanes" /> | **[LanternLanes 流光保龄球](LanternLanes/README.md)**<br />`com.riba2534.lanternlanes` | 原地按住侧握把取球，前摆时松开握把键。坐着玩可选「坐姿短摆」，也可在操作台点「辅助发球」。 | [LanternLanes-v2.2.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.2.0/LanternLanes-v2.2.0-release.apk) |
| <img src="PulseFoundry/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" width="44" alt="PulseFoundry" /> | **[PulseFoundry 星港鼓房](PulseFoundry/README.md)**<br />`com.riba2534.pulsefoundry` | 坐稳后进「调鼓与校准」调好鼓位。先试「自由演奏」，再选「跟练」。跟着彩圈抬腕落槌，无需扣扳机。 | [PulseFoundry-v2.2.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.2.0/PulseFoundry-v2.2.0-release.apk) |
| <img src="ClockworkIsles/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" width="44" alt="ClockworkIsles" /> | **[ClockworkIsles 榫间奇境](ClockworkIsles/README.md)**<br />`com.riba2534.clockworkisles` | 坐在工作台前点「教学」。按住扳机抓取底座，对准榫口后松开。按 B 或 Y 看提示，也可用「辅助」选件、转向和试装。 | [ClockworkIsles-v2.2.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.2.0/ClockworkIsles-v2.2.0-release.apk) |
| <img src="NeonHarbor/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" width="44" alt="NeonHarbor" /> | **[NeonHarbor 雾港夜行](NeonHarbor/README.md)**<br />`com.riba2534.neonharbor` | 点「导航 X」打开地图，按鱼市、轨道、船坞、天桥的顺序敲响声标。收起地图后走到红钮旁扣扳机，或在地图上点「前往声标」再点「敲响」。支持坐姿和站姿。 | [NeonHarbor-v2.1.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/neon-harbor-v2.1.0/NeonHarbor-v2.1.0-release.apk) |
| <img src="assets/logos/abyssal-garden.png" width="44" alt="AbyssalGarden" /> | **[AbyssalGarden 深海花园](AbyssalGarden/README.md)**<br />`com.riba2534.abyssalgarden` | 选「潜入深海」自由游动，或选「**鲸歌寻舱**」。在鲸尾和水母亮带分别发声呐，进舱听三声示范，用左、右扳机回奏低、高音。也可选「单手寻舱」。 | [AbyssalGarden-v2.0.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/AbyssalGarden-v2.0.0-release.apk) |
| <img src="assets/logos/crimson-loong.png" width="44" alt="CrimsonLoong" /> | **[CrimsonLoong 赤龍](CrimsonLoong/README.md)**<br />`com.riba2534.crimsonloong` | 默认自由观影，按 B 换机位。控制台选「**双龍御珠**」开始双手柄挑战。握住右握把托珠，扣右扳机蓄焰。光环变金时松开右扳机、扣左扳机引雷，共三拍。 | [CrimsonLoong-v2.0.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/CrimsonLoong-v2.0.0-release.apk) |
| <img src="assets/logos/oil-paint-3d.png" width="44" alt="OilPaint3D" /> | **[OilPaint3D 立体油画世界](OilPaint3D/README.md)**<br />`com.riba2534.oilpaint3d` | 在极光画室选「**借火入画**」。用右扳机点金盏后松开，沿亮点描三笔，也可用面板辅助。选「去溪桥」引流，让三片叶中至少两片归湾。回访仍选「借火入画」续画。 | [OilPaint3D-v2.0.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/OilPaint3D-v2.0.0-release.apk) |
| <img src="assets/logos/star-drift.png" width="44" alt="StarDrift" /> | **[StarDrift 星轨漂移](StarDrift/README.md)**<br />`com.riba2534.stardrift` | 标题页按 X 进入「**首弯练习**」。右扳机给油，推摇杆转弯时按住握把漂移，亮格后松开小喷。回到标题页按 A 跑三圈正赛，或选静态车库、模拟驾驶回放。 | [StarDrift-v2.0.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/StarDrift-v2.0.0-release.apk) |
| <img src="SkyCoaster/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png" width="44" alt="SkyCoaster" /> | **[SkyCoaster 云巅过山车](SkyCoaster/README.md)**<br />`com.riba2534.skycoaster` | 站台默认舒适观景。坐稳后按下任一摇杆居中，点「确认出发」。想计分可在出发前选「**星环挑战**」，按原生仪表提示扣扳机或点按。游戏不调用系统相机。 | [SkyCoaster-v2.0.0-release.apk](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/SkyCoaster-v2.0.0-release.apk) |
| <img src="assets/logos/iphone-duo.png" width="44" alt="IPhoneDuo" /> | **[IPhoneDuo](IPhoneDuo/README.md)**<br />`com.riba2534.iphoneduo` | **Mixed Stage · VR 旗舰影棚 ↔ MR 透视**<br />双屏 0°–180° 连续柔性折叠、星光白 / 夜空色、2K 原创屏显、双手抓取缩放、注视捏合与 MR 桌面放置 | `v1.0.0`<br />[首版 APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/IPhoneDuo-v1.0.0-debug.apk) |
| <img src="assets/logos/hello-pico.png" width="44" alt="HelloPico" /> | **[HelloPico](HelloPico/README.md)**<br />`com.riba2534.hellopico` | **Planar Window · 极简空间入门模板**<br />基于官方 Planar 模板构建的最小 SpatialUI 平面窗口与交互计数器，用于开发环境与真机链路冒烟验证 | `v1.0.0`<br />[首版 APK](https://github.com/riba2534/pico-apps/releases/download/v1.0.0/HelloPico-v1.0.0-debug.apk) |

## 实机画面

以下为 PICO Space Pro 的合成截屏。潮汐、流光、星港和榫间取自 2.2.0 开发版，雾港取自 2.1.0 开发版，星轨、赤龍、深海和过山车取自 2.0 开发版。取景时头显静置，无真人佩戴，使用调试机位、辅助演示或回放。油画沿用早前开发版的雪脊图。点击游戏名可看原图和取景说明。

<table>
  <tr>
    <td align="center"><img src="assets/screenshots/tide-pong/serve.png" alt="桌边的红拍、橙球和对台目标圈" width="420" /><br /><a href="TidePong/README.md#实机画面">潮汐乒乓</a> · 桌边的红拍、橙球和对台目标圈（调试发球机位）</td>
    <td align="center"><img src="assets/screenshots/lantern-lanes/release.png" alt="出手后的蓝球和右侧回球架" width="420" /><br /><a href="LanternLanes/README.md#实机画面">流光保龄球</a> · 出手后的蓝球和右侧回球架（固定机位模拟摆臂回放）</td>
  </tr>
  <tr>
    <td align="center"><img src="assets/screenshots/pulse-foundry/kit.png" alt="跑道旁的鼓房与整套鼓架" width="420" /><br /><a href="PulseFoundry/README.md#实机画面">星港鼓房</a> · 跑道旁的鼓房与整套鼓架（调试外部机位，辅助演奏）</td>
    <td align="center"><img src="assets/screenshots/clockwork-isles/mill.png" alt="装配完成的水车小屋" width="420" /><br /><a href="ClockworkIsles/README.md#实机画面">榫间奇境</a> · 装配完成的水车小屋（调试装配演示）</td>
  </tr>
  <tr>
    <td align="center"><img src="assets/screenshots/neon-harbor/market-entrance.png" alt="灯笼和摊位之间的九里面馆，雨水映着招牌" width="420" /><br /><a href="NeonHarbor/README.md#实机画面">雾港夜行</a> · 从街口望向九里面馆</td>
    <td align="center"><img src="assets/screenshots/neon-harbor/bridge.png" alt="天桥上的声标、桥下的船和对岸的潮汐电台" width="420" /><br /><a href="NeonHarbor/README.md#实机画面">雾港夜行</a> · 从天桥看水道和潮汐电台</td>
  </tr>
  <tr>
    <td align="center"><img src="assets/screenshots/abyssal-garden/whale-tail.png" alt="鲸尾形礁石与浮游水母" width="420" /><br /><a href="AbyssalGarden/README.md#实机画面">深海花园</a> · 高画质调试机位</td>
    <td align="center"><img src="assets/screenshots/crimson-loong/fire-and-ice.png" alt="山谷楼阁上空的冰火交汇" width="420" /><br /><a href="CrimsonLoong/README.md#实机画面">赤龍</a> · 山谷全景暂停在 64.5 秒</td>
  </tr>
  <tr>
    <td align="center"><img src="assets/screenshots/oil-paint-3d/aurora-ridge.jpg" alt="极光雪脊上的提灯旅人" width="420" /><br /><a href="OilPaint3D/README.md#实机画面">立体油画世界</a> · 早前开发版的极光雪脊</td>
    <td align="center"><img src="assets/screenshots/star-drift/corner-flare.png" alt="赛车入弯时的车尾火焰" width="420" /><br /><a href="StarDrift/README.md#实机画面">星轨漂移</a> · 模拟驾驶，居中取景</td>
  </tr>
  <tr>
    <td align="center"><img src="assets/screenshots/sky-coaster/waterfall.png" alt="列车沿海面驶向码头与瀑布" width="420" /><br /><a href="SkyCoaster/README.md#实机画面">云巅过山车</a> · 舒适观景，原生仪表</td>
    <td align="center"><img src="assets/screenshots/iphone-duo/vr-half-fold.jpg" alt="IPhoneDuo 在影棚中折叠至 110°" width="420" /><br /><a href="IPhoneDuo/README.md">IPhoneDuo</a> · 首版影棚画面</td>
  </tr>
</table>

### 开发版更新间隔

在同一台静置、无人佩戴的 PICO Space Pro 上，使用开发版单独计时，期间不截图。每秒更新次数为应用更新回调的完整间隔数除以总秒数，P95 为间隔的第 95 百分位。雾港的夜市和天桥分别启动应用，各测 30 秒。

2.2.0 开发版另测了四款游戏的更新回调。潮汐乒乓三段演示分别为每秒 89.58、87.66、88.69 次，流光保龄球为 88.88 次，榫间奇境交互时约为 86.1 次。星港鼓房演奏段剔除首批后每秒更新约 89.60 次，2,693 个间隔中有 96 个超过 22.22 毫秒。

各场景负载不同，不能据此排名或推算提交帧率、双眼显示效果或发行包性能。计时未覆盖真人佩戴、实体手柄操作、眩晕或听感。

| 游戏 | 取样场景 | 完整间隔数 | 每秒更新次数 | P95 毫秒 |
| --- | --- | ---: | ---: | ---: |
| 雾港夜行 | 夜市 | 1351 | 45.00 | 22.78 |
| 雾港夜行 | 天桥 | 2699 | 89.97 | 11.53 |
| 星轨漂移 | 图集仪表，模拟驾驶 | 2965 | 89.91 | 11.535 |
| 赤龍 | 常规山谷全景，第 48 至 78 秒 | 1163 | 38.75 | 35.723 |
| 深海花园 | 高档鲸尾，约 30 秒 | 900 | 30.00 | 34.640 |
| 立体油画世界 | 极光雪脊稳定段 | 1587 | 87.91 | 11.588 |
| 云巅过山车 | 原生仪表，舒适观景整圈行进 | 10681 | 89.96 | 11.836 |

- 星轨由电脑驾驶。赤龍在第 63 至 67.5 秒进入对波时，每秒约更新 30 次。
- 深海在同一位置切到中、低档，每秒分别更新 30.00、43.16 次。油画到达木屋、画架 3 秒后分别为 89.37、87.81 次，未计切场。
- 过山车行进中有 156 个间隔超过 22.22 毫秒，阶段切换时还有更长的间隔。

## 快速安装到 PICO 头显

### 1. 下载与核验

从[应用一览](#应用一览)下载所选 APK 和同版 `SHA256SUMS.txt`，放在同一目录。请确认校验结果中出现所选文件并显示 `OK`。以下安装步骤以深海花园为例。

```bash
# macOS
shasum -a 256 --ignore-missing -c SHA256SUMS.txt
# Linux
sha256sum --ignore-missing -c SHA256SUMS.txt
```

**GitHub 侧载签名。** v2.2.0 四款游戏、雾港夜行和 v2.0.0 五款游戏的 `-release.apk` 均为不可调试、非测试的 Release 构建。它们沿用首版的 Android 开发证书（Android Debug）签名，仅供侧载，未使用商店发行签名。开发证书不会开启调试功能。

将 Android SDK Build Tools 35.0.0 所在目录加入 `PATH`，执行以下命令。确认验证通过、签名者仅一名，且证书 SHA-256 为 `783b25241454617eb356e3c61c753bb1b8f1d8426b8d8a1d3275298e89ec16c8`。

```bash
apksigner verify --verbose --print-certs AbyssalGarden-v2.0.0-release.apk
```

### 2. 通过 USB 安装

在 PICO Space Pro 上开启开发者模式，连接电脑并允许 USB 调试。使用 Android 平台工具安装已核验的包，之后从应用库启动。安装其他应用时，请把验签和安装命令中的文件名都换成表中对应的文件名。

```bash
adb install -r AbyssalGarden-v2.0.0-release.apk
```

原位升级时，请核对应用 ID（包名）相同、签名证书兼容、版本码不降低，并保留应用数据。自编调试包通常使用另一张证书。校验失败、签名不符或需要降级时请停止，别卸载或清除数据。不能保证跨签名覆盖、降级或换机后仍可读取存档。 v2.2.0 四款游戏在本机保存记录，不提供云同步。

### 3. 启动、重玩与退出

v2.2.0 的四款新游戏不会替换此前的应用。v2.0.0 中从首版升级的四款游戏保留原应用 ID 和启动入口。请从头显应用库打开游戏，等加载画面消失、菜单可以操作后再开始。暂停、隐藏菜单和回站都不会退出应用。要关闭游戏，请使用头显的系统界面。

- 潮汐和流光按 B 或 Y 暂停或继续。潮汐点「重开」，流光在「模式与重开」里选新局。两款都按操作方式分榜，不保存未打完的比赛。
- 星港演奏时按 B 或 Y 暂停，可继续、重开或回到鼓房。只有演完一整曲才会更新对应最佳成绩。
- 榫间点「暂停」后可继续拼装。按 B 或 Y 切换提示。点「工具 → 重开 → 确认重开」会清空当前机关的装配步骤，保留完成记录和展品。
- 雾港从九里面馆开始，按 B 暂停或继续，地图里点「重来」清零进度。按 Home 返回共享空间，系统返回键不会退出。进程结束后不保存进度。
- 深海在同一次潜游中可从菜单继续或重新寻舱。赤龍点「再试」重开挑战。两款都只保留本次运行的进度。
- 星轨正赛记录本机最佳圈与轨迹。油画只存一幅挑战画作，「再画一幅」会替换它。过山车只在挑战到站结算时保存各档最佳分。

## 从源码构建

### 环境要求

| 工具 | 要求 | 说明 |
| --- | --- | --- |
| **JDK** | 21 | 将 `JAVA_HOME` 指向 JDK 21 |
| **Android SDK** | API 35、Build Tools 35.0.0 | 设置 `ANDROID_HOME` 或在子项目的 `local.properties` 配置 `sdk.dir` |
| **PICO Spatial SDK** | 6.3.4 | 各工程已配置 Maven 仓库，首次构建需要下载依赖 |
| **目标架构** | `arm64-v8a` | 面向 PICO Space Pro（PICO OS 6.3+） |

### 构建单个应用

从[仓库](https://github.com/riba2534/pico-apps)获取对应版本源码。进入任一游戏目录即可单独运行测试、Android Lint 静态检查和构建。

```bash
cd AbyssalGarden
nice -n 10 ./gradlew --max-workers=2 --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
nice -n 10 ./gradlew --max-workers=2 --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

调试包在 `app/build/outputs/apk/debug/app-debug.apk`。正式构建先生成 `app/build/outputs/apk/release/app-release-unsigned.apk`，签名后才能安装。

### 资源来源与重建

日常构建可直接使用仓库内的源文件和资源。油画的预烘步骤由 Gradle 自动执行。重建命令和依赖详见各应用说明。

| 游戏 | 资源与生成方式 |
| --- | --- |
| [潮汐乒乓](TidePong/README.md#物理和资源) | 海边球馆、球拍、贴图、图标和击球声由随仓工具生成。 |
| [流光保龄球](LanternLanes/README.md#来源与重建) | 网格、枫木纹和图标由 `tools/bake.py` 生成，音效由 `tools/sound.py` 合成。 |
| [星港鼓房](PulseFoundry/README.md#资源与来源) | 场景和材质随包提供，曲目及鼓声由代码编排与合成。构建直接使用随仓的两层彩图、两张距离场和启动图。 |
| [榫间奇境](ClockworkIsles/README.md#资源来源) | 工作台和三套机关由 `tools/build.py` 生成，图标由 `tools/emblem.py` 绘制。 |
| [雾港夜行](NeonHarbor/README.md#场景与素材再生成) | 原创街区、图标和材质由项目工具生成，声音实时合成。两种构建共用[着色器源码](NeonHarbor/tools)。调试版的检视材质、回放和精确计时工具不进入发行包。 |
| [深海花园](AbyssalGarden/README.md#重新生成资源) | 改写自 Noniv 的 Abyssal Garden，见[随包 MIT 声明](AbyssalGarden/app/src/main/assets/THIRD_PARTY_NOTICES.txt)。用 [C++ 生成器](AbyssalGarden/tools/gen_abyssal.cpp)重建网格和纹理，用[着色器脚本](AbyssalGarden/tools/build_shaders.py)与 Spatial Editor 的 `spatialbundle` 离线打包。常规构建使用仓内 `abyssal.bundle`，重新编译着色器时二进制可能不同。 |
| [赤龍](CrimsonLoong/README.md#素材与重建) | 首版题材参考 Crimson Loong。2.0 用[本项目生成器](CrimsonLoong/tools/forge.py)生成龙、山谷、镜头、纹理和音乐，以 `WonderPackTest` 重建程序纹理缓存，无需旧网页素材。 |
| [立体油画世界](OilPaint3D/README.md#代码与素材来源) | 改写自 Patch 的 Oil paint。部分代码采用 MIT 许可，原作程序绘制的美术采用 CC0 1.0，见[随包声明](OilPaint3D/app/src/main/assets/THIRD_PARTY_NOTICES.txt)。`:baker:bake` 预烘图集、地形和网格，[音频脚本](OilPaint3D/tools/gen_audio.py)合成声源。 |
| [星轨漂移](StarDrift/README.md#结构与资源来源) | 在运行时生成原创赛车、赛道和星空，用[固定种子的音频脚本](StarDrift/tools/gen_audio.py)重建 13 个音效。 |
| [云巅过山车](SkyCoaster/README.md#构建和复现) | 轨道、山海和座舱由程序生成。[生成器](SkyCoaster/tools/forge.py)可重建原创图标、地貌和表面纹理、九段音频。 |

## 仓库结构与版本发布

```text
pico-apps/
├── README.md                 # 仓库总览与安装构建指南
├── LICENSE                   # MIT 开源协议
├── assets/
│   ├── logos/                # 仓库与首版应用图标，其余游戏直接引用工程图标
│   └── screenshots/          # 按应用归档的实机空间截屏
├── scripts/
│   ├── release.sh            # 本地测试、构建、签名与校验
│   └── test_release.py       # 隔离测试打包和发布流程
├── AbyssalGarden/            # 深海花园
├── CrimsonLoong/             # 赤龍
├── OilPaint3D/               # 立体油画世界
├── StarDrift/                # 星轨漂移
├── SkyCoaster/               # 云巅过山车
├── NeonHarbor/               # 雾港夜行
├── TidePong/                # 潮汐乒乓
├── LanternLanes/            # 流光保龄球
├── PulseFoundry/            # 星港鼓房
├── ClockworkIsles/          # 榫间奇境
├── IPhoneDuo/                # 双屏折叠空间展品
└── HelloPico/                # PICO Spatial SDK Planar 入门工程
```

### 版本发布规范与自动化脚本

[打包脚本](scripts/release.sh)默认只在本机运行，`--dry-run` 显式指定本地演练。表中的发行命令会执行构建与签名，演练时不上传。使用新的输出目录，默认路径为 `dist/<tag>/`。如需用 `--out-dir` 自定义路径，请为这次打包单独指定仓库外尚不存在的新目录。已有目录不会被覆盖，若输出目录混入其他 APK，脚本也会中止。`--out-dir` 和 `--notes-file` 后必须提供路径。含空格的路径用引号括起，文件名以 `-` 开头时加 `./` 前缀。

| 范围 | 标签 | 文件名 | 本地命令示例 |
| --- | --- | --- | --- |
| 四款新游戏 Release | `v2.2.0` | `<AppName>-v2.2.0-release.apk` × 4 | `nice -n 10 ./scripts/release.sh --daily v2.2.0 --release --dry-run` |
| 雾港夜行 Release | `neon-harbor-v2.1.0` | `NeonHarbor-v2.1.0-release.apk` | `nice -n 10 ./scripts/release.sh --app NeonHarbor v2.1.0 --release --dry-run` |
| 五款游戏 Release | `v2.0.0` | `<AppName>-v2.0.0-release.apk` × 5 | `nice -n 10 ./scripts/release.sh --games v2.0.0 --dry-run` |
| 单款游戏 Release | `star-drift-v2.0.0` | `StarDrift-v2.0.0-release.apk` | `nice -n 10 ./scripts/release.sh --app StarDrift v2.0.0 --release --dry-run` |

`--daily v2.2.0 --release` 只打包潮汐乒乓、流光保龄球、星港鼓房和榫间奇境，生成四个签名 APK 和一份四行校验清单。本组不接受单款、调试版或预发布参数。

`--games v2.0.0` 只打包深海花园、赤龍、立体油画世界、星轨漂移和云巅过山车。雾港仅接受 `--app NeonHarbor v2.1.0 --release`，输出一个 APK 和一份单行清单，单独发布时不设为默认最新。命令版本必须匹配各工程的 `versionName`，`versionCode` 按 `X × 10000 + Y × 100 + Z` 计算。脚本不改版本。

Debug 仅供本地打包。支持单款调试的旧工程使用 `--app` 时可省略 `--release`。旧选项 `--all v1.0.0` 仅适用于首版六款版本一致的检出，当前版本混用会中止，无法生成校验清单。Release 不能跳过构建或测试。Debug 即使使用 `--skip-build`，也需要 Android SDK Build Tools 35.0.0 的 `aapt` 读取实际 APK 并核对版本。

签名者在仓库外保管首版密钥库，设置 `PICO_KEYSTORE` 和 `PICO_KEY_ALIAS`。脚本从标准输入读取一次口令，库和密钥使用相同口令。勿提交本地配置、口令或密钥库。脚本逐项运行正式版测试、Lint 和构建，核对包名、版本、启动入口、架构、调试及测试标记、ZIP 对齐和签名指纹，最后生成并复核 `SHA256SUMS.txt`。

将表中命令的 `--dry-run` 换成 `--publish` 才会创建标签及 [GitHub Release](https://github.com/riba2534/pico-apps/releases)。使用 `--daily` 或 `--app` 发布时必须保留 `--release`。此时脚本在构建前和上传前检查工作区干净、当前提交与远端 `main` 一致且远端标签不存在。可用 `--notes-file` 指定发布说明。

构建中断后请使用新目录重试。若上传中断，先核对远端标签、发布草稿和附件。运行 `python3 scripts/test_release.py` 可用本地替身回归测试发布流程，无需连接 GitHub 或使用真实签名材料。

## 致谢、版权与免责声明

本仓库自研代码按 [MIT License](LICENSE) 开源。深海花园和立体油画世界的第三方代码与美术按[各自来源及许可](#资源来源与重建)分发。PICO 与 Android 运行库遵循各自许可。

IPhoneDuo 为非官方、非商业的 PICO Spatial SDK 空间渲染与折叠交互学习演示，与 Apple Inc. 没有关联或背书。相关产品名称、商标及工业设计外观版权归各自权利人所有。
