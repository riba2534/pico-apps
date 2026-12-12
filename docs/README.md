# PICO Space Pro 游戏验机记录与开发工具参考

2026 年 12 月 12 日 · [返回应用一览](../README.md#应用一览) · [安装与验签](../README.md#快速安装到-pico-头显)

同一台 PICO Space Pro 上的十款游戏均已从开发包原位升级到 GitHub 发行包。逐项回读后，十个已安装 APK 的 SHA-256 全部与公开下载件一致。下面分别记录安装结果、开发版测量方法，以及可用于复查的第三方工具。

## 发行包核验

三个版本分别提供下载。每份校验清单只覆盖同一行的游戏。点击游戏名可查看操作说明和头显截图。

| 发行版 | 游戏 | SHA-256 | 安装后匹配 |
| --- | --- | --- | ---: |
| [v2.2.0](https://github.com/riba2534/pico-apps/releases/tag/v2.2.0) | [潮汐乒乓](../TidePong/README.md)、[流光保龄球](../LanternLanes/README.md)、[星港鼓房](../PulseFoundry/README.md)、[榫间奇境](../ClockworkIsles/README.md) | [下载清单](https://github.com/riba2534/pico-apps/releases/download/v2.2.0/SHA256SUMS.txt) | 4/4 |
| [neon-harbor-v2.1.0](https://github.com/riba2534/pico-apps/releases/tag/neon-harbor-v2.1.0) | [雾港夜行](../NeonHarbor/README.md) | [下载清单](https://github.com/riba2534/pico-apps/releases/download/neon-harbor-v2.1.0/SHA256SUMS.txt) | 1/1 |
| [v2.0.0](https://github.com/riba2534/pico-apps/releases/tag/v2.0.0) | [星轨漂移](../StarDrift/README.md)、[云巅过山车](../SkyCoaster/README.md)、[赤龍](../CrimsonLoong/README.md)、[立体油画世界](../OilPaint3D/README.md)、[深海花园](../AbyssalGarden/README.md) | [下载清单](https://github.com/riba2534/pico-apps/releases/download/v2.0.0/SHA256SUMS.txt) | 5/5 |

每款游戏分别核对升级前的版本与证书、覆盖安装的系统回执、安装后从设备读回的 APK。最后再对十款做了一次集中只读复查。应用的用户标识和首次安装时间均未变化，期间没有卸载或清除数据。星轨漂移首次安装命令返回错误，重新读取确认仍为旧包后，修正安装参数，另做了一次完整核验。

- **签名**　这些 APK 均为不可调试的 Release 构建，沿用 Android 开发证书供侧载。第三方或自行构建的同名包可能使用不同证书，安装前请先比对签名。
- **存档**　覆盖安装保留了应用数据目录。没有在发行版中打开个人作品或成绩，未验证实际读档，也无法保证尚未结算的进度能恢复。

## 怎么读实测数据

开发版在无人佩戴的静置头显上分轮取景和计时。共核对 74 组记录、129 张原图，含未采用的调试方案。计时期间不截图。详见[开发版更新间隔](../README.md#开发版更新间隔)。

| 观察 | 读数说明 |
| --- | --- |
| 雾港夜行在夜市每秒更新 45.00 次，天桥为 89.97 次 | 两站分别启动并采样约 30 秒。单个机位不能代表整座街区。 |
| 云巅过山车舒适观景行进段平均每秒更新 89.96 次 | 原生仪表下，10,681 个更新间隔里有 156 个超过 22.22 毫秒。平均值会掩盖局部停顿。 |
| 星港鼓房辅助演奏段平均每秒更新 89.60 次 | 剔除首批后，2,693 个更新间隔里有 96 个超过 22.22 毫秒。辅助演奏不能验证真人击打延迟。 |

每秒更新次数取自应用回调。没有测量正式包的实际提交帧率、双眼显示帧率、真人手柄体验或佩戴舒适度。

## PICO Space Pro Kit 调研

[Boulea7/pico-space-pro-kit](https://github.com/Boulea7/pico-space-pro-kit/tree/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f) 是独立的第三方开发工具集。本节依据其源码和 [v0.3.0 发行说明](https://github.com/Boulea7/pico-space-pro-kit/releases/tag/v0.3.0) 整理。本次验机没有使用这套工具，玩家运行游戏也无需安装它。

| 复查目标 | 可参考的实现 | 使用时要区分什么 |
| --- | --- | --- |
| 空间面板和安装包 | [界面检查规则](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/tools/spatial-lint/src/rules.mjs) · [发行前检查](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/internal/system/preflight.go) | 30 条静态规则覆盖字号、点击区域、间距和打包等问题。透视下的裁切、遮挡和实际可读性还需回看原图。 |
| 真实手柄和体感追踪 | [手柄与追踪器测试工程](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/examples/controller-tracker-harness/README.md) | 可观察双手柄位姿、扳机、握把、震动和腰踝追踪。记录时要区分硬件输入与模拟预览。 |
| 空间截图 | [取景逻辑](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/internal/xr/inspect_capture.go#L298-L351) | 空间截图失败时默认允许退回普通安卓截图。验收时应核实实际取景方式，避免混用两类图片。 |
| 卡顿与稳定性 | [Perfetto 性能追踪](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/internal/xr/dev_perf_workspace.go#L206-L272) · [长时间运行测试](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/internal/xr/inspect_capture.go#L619-L755) | 前者适合追查特定场景耗时。后者检查进程、内存、崩溃和无响应，无法据此得出双眼帧率。 |

另外可参考[系统应用功能目录](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/docs/APP_FUNCTIONS_CATALOG.md)和[离线模型与内存预算](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/docs/SM8850P_OFFLINE_BENCHMARKS.md)。目录中的 294 条是作者在特定固件上收集的静态声明，各项能否调用需按设备核实。工具集的[初始化脚本](https://github.com/Boulea7/pico-space-pro-kit/blob/2cb3e38e05b939e5c0e97cfdee1531f7469e8f7f/scripts/one-click-setup.sh)会在确认后修改设备后台策略、电脑无线连接和音频设置。单独查阅示例和规则无需执行初始化。
