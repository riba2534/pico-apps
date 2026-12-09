# HelloPico

第一个 PICO Spatial SDK 应用，用来验证从写代码到上真机的整条链路。

## 现在做什么
启动后在空间里显示一块平面窗口（planar WindowContainer）：标题“你好，PICO”、一行说明文字、一个点击计数按钮。

## 为什么这样搭
- 用 `pico-cli project create --sdk-type spatial --template planar` 生成。planar 最接近传统 Android 应用，适合入门。
- 只在模板的 `HomePage` 里加内容，其余保持模板原样，方便以后对照官方模板升级。

## 关键文件
| 文件 | 作用 |
|---|---|
| `app/src/main/java/com/riba2534/hellopico/platform/SpatialApplication.kt` | `Application` 入口，`launch(::mainApp)` 启动空间应用 |
| `app/src/main/java/com/riba2534/hellopico/platform/LaunchActivity.kt` | 继承 `SpatialLaunchActivity` 的启动 Activity |
| `app/src/main/java/com/riba2534/hellopico/Main.kt` | `mainApp`：创建 `DefaultWindowContainer`，外层包 `PicoTheme` |
| `app/src/main/java/com/riba2534/hellopico/content/HomePage.kt` | 窗口里的 Compose 内容 |
| `app/src/main/AndroidManifest.xml` | WindowContainer 的 id、形态（1 = Planar）、默认尺寸等 meta-data |
| `gradle/libs.versions.toml` | Spatial SDK BOM 6.3.4、AGP 8.13.2、Kotlin 2.1.20 |

## 已用到的 Spatial SDK 能力
SpatialUI（`com.pico.spatial.ui.design`：`Text`、`Button`、`PicoTheme`），以及 planar `DefaultWindowContainer`。还没有用 ECS Entity 或 3D 模型（模板自带的 `assets/box.usdz` 没有使用）。

## UI 规则
所有 2D UI 只用 SpatialUI，根节点包 `PicoTheme`。颜色和字体走 `PicoTheme.colorScheme.*`、`PicoTheme.typography.*`，不写死数值。禁止引入 `androidx.compose.material`、`material3`、`MaterialTheme`。

## 构建、安装、运行
```shell
# 本机唯一的 JDK 是 pico-cli 自带的 JDK 21
JAVA_HOME=~/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home ./gradlew assembleDebug
pico-cli device list                       # 查看已连接的真机序列号，或模拟器 emulator-5554
pico-cli app install app/build/outputs/apk/debug/app-debug.apk
pico-cli app launch com.riba2534.hellopico
pico-cli app watch-crash com.riba2534.hellopico
pico-cli capture screenshot --spatial --size 1920x1080 -o /tmp/hellopico.png
```

## 可以继续往哪走
1. 在窗口旁边放一个 3D 物体：用模板自带的 `box.usdz`，学习 `SpatialView` 和 ECS Entity。
2. 做成实用小面板：跟随头部的时间、电量、日程信息。
3. 换成 volumetric 或 stage 形态，体验有体积的内容或全沉浸场景。
