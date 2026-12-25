# 触控演示（TouchDemo）

Android TV 多点触控综合演示应用：通过 HID 雷达 / 触控设备读取原始触点，展示**画板、游戏、视频控制、PPT 控制**四大模块。

- 包名：`cn.readpad.touchdemo`
- 当前版本：**v1.3**（`versionCode 4`）
- 技术栈：纯 Java 自绘 UI（无 AndroidX），`minSdk 21` / `targetSdk 34`
- 适配：横屏 Android TV（1920×1080），同时支持遥控器按键与鼠标兜底操作

> 说明：下方图片是按应用实际配色与布局绘制的高保真示意图（非电视实拍截图），用于快速了解各页面结构。

## 图片展示

### 主页 · 功能总览

| 主页 | 功能模块 |
| --- | --- |
| ![主页](docs/images/01-home.png) | ![功能模块](docs/images/09-modules.png) |

### 画板

多点书写、颜色 / 粗细切换、白板 / 黑板 / 网格 / 网格29×29 画布（网格29×29 左侧标行号、下侧标列号，均从 0 开始）、加速配置（硬件加速开关、轨迹预测强度关闭 / 弱 / 中 / 强、预测轨迹标识开关）、一键清屏；左上角统一返回。

![画板](docs/images/02-board.png)

### 游戏

| 游戏列表 | 打地鼠 |
| --- | --- |
| ![游戏列表](docs/images/03-game-list.png) | ![打地鼠](docs/images/04-mole.png) |

| 拼音闯关 | 数学天平 |
| --- | --- |
| ![拼音闯关](docs/images/05-pinyin.png) | ![数学天平](docs/images/06-math.png) |

### 视频控制与 PPT 控制

| 视频控制 | PPT 控制 |
| --- | --- |
| ![视频控制](docs/images/07-video.png) | ![PPT 控制](docs/images/08-ppt.png) |

## 功能模块

| 模块 | 说明 |
| --- | --- |
| **画板** | 多点同时书写；右上角工具栏：画布（白板 / 黑板 / 网格 / 网格29×29）、颜色、粗细、加速、清屏；「加速」弹出配置页：硬件加速开关、轨迹预测（预测强度：关闭 / 弱 / 中 / 强，对应外推 60 / 100 / 200ms；预测轨迹标识：开=黄色预测笔迹，关=跟随画板墨色）、返回；预测轨迹以与真实书写相同的笔宽实色绘制；实时显示识别到的设备与帧率。 |
| **打地鼠** | 点触反应训练，先进入设置页选择难度（简单 / 普通 / 困难）与模式（单人模式 / 双人PK），一局 30 秒；对局中显示得分、倒计时、最高连击与命中率。 |
| **拼音闯关** | 看汉字选声母、韵母拼出正确拼音（共 10 关）；答错可重试，顶部显示关卡进度与得分。 |
| **数学天平** | 拖动下方数字到天平托盘使等式平衡（如 `4 + 3 = ?`，或 `? + ?` 双空）；开始页带玩法示意动画（`1 + 2` 拖入 `3` 出现笑脸）。 |
| **视频控制** | 底部 5 个操作按钮：快退 10s、播放 / 暂停、快进 10s、音量 -、音量 +；视频区叠加进度条与播放状态。 |
| **PPT 控制** | 内置 10 页示例幻灯片：左右滑动或点击两侧翻页、顶部呼出缩略图、左下结束放映、右下黑屏、轻触恢复。 |

### 统一交互

- **所有页面左上角均有「返回」按钮**（主页除外），触控点击或遥控器返回键均可返回上级页面。
- 遥控器：方向键移动焦点，OK 确认；支持鼠标点击兜底。
- 各模块在 `onStop` 时释放 HID 读取资源，切回页面自动恢复。

## 输入与调试

应用通过 `HidrawAutoReader` 自动扫描 `/dev` 下的 `hidraw` 节点，识别雷达 / 触控设备并解析原始 HID 报文（11 字节单触点报文：`[state<<6|id, X lo, X hi, Y lo, Y hi, 填充×5, count]`，坐标范围 `0..16384`），转换为 `TouchPoint` 分发给当前页面。

无雷达硬件时可通过 adb 广播注入原始报文或合成触点进行验证：

```bash
# 注入 11 字节 HID 十六进制报文（可附带 source / mode）
adb shell "am broadcast -a cn.readpad.touchdemo.DEBUG_HEX --es hex 4048056B04000000000001"

# 合成双指轨迹自测（持续秒数、帧率）
adb shell "am broadcast -a cn.readpad.touchdemo.DEBUG_SELFTEST --ei seconds 6 --ei fps 50"
```

日志统一 TAG 为 `TouchDemo`，可通过 `adb logcat -s TouchDemo` 查看自动识别、触点注入与各页面操作日志。

## 构建与运行

环境：JDK 17、Android SDK（compileSdk 34）、Gradle 7.3.3 / AGP 7.2.1。

```bash
# 构建综合演示 APK（:app）
gradle -p TouchDemo :app:assembleDebug
# 输出：TouchDemo/app/build/outputs/apk/debug/app-debug.apk

# 构建精简独立画板 APK（:app-board，包名 cn.readpad.whiteboard）
gradle -p TouchDemo :app-board:assembleDebug
# 输出：TouchDemo/app-board/build/outputs/apk/debug/app-board-debug.apk

# 安装到设备
adb install -r TouchDemo/app/build/outputs/apk/debug/app-debug.apk
adb install -r TouchDemo/app-board/build/outputs/apk/debug/app-board-debug.apk

# 启动主页 / 独立画板
adb shell am start -n cn.readpad.touchdemo/.MainActivity
adb shell am start -n cn.readpad.whiteboard/cn.readpad.touchdemo.board.BoardActivity
```

### 精简独立画板 APK

`app-board` 是只依赖 `:board`（含 `:core`）的薄壳应用，仅打包画板页面与图标资源（约 100 KB），用于电视侧边栏「画板」入口（硬编码包名 `cn.readpad.whiteboard`）或单独安装。与主 App 共用同一份画板代码，差异通过资源覆盖实现：标题为「hid多点画板」、不显示左上角返回按钮、调试广播为 `cn.readpad.whiteboard.DEBUG_HEX` / `.DEBUG_SELFTEST`。
## 版本发布

历史发布版本保存在 `release/` 目录，按版本号分目录存放：

| 版本 | 版本号 | 安装包 | 说明 |
| --- | --- | --- | --- |
| v1.0 | 1 / 1.0 | [release/v1.0/TouchDemo-v1.0.apk](release/v1.0/TouchDemo-v1.0.apk) | 首个正式发布版本：画板、游戏（拼音闯关 / 数学天平 / 打地鼠）、视频控制、PPT 控制；统一左上角返回按钮。 |
| v1.0 | 1 / 1.0 | [release/v1.0/hidDrawboard-v1.0.apk](release/v1.0/hidDrawboard-v1.0.apk) | 精简独立画板（包名 `cn.readpad.whiteboard`）。 |
| v1.1 | 2 / 1.1 | [release/v1.1/TouchDemo-v1.1.apk](release/v1.1/TouchDemo-v1.1.apk) | 工程重构为多模块（`core` / `board` / `app` / `app-board`），画板代码由两个 APK 共享；功能与 v1.0 一致。 |
| v1.1 | 2 / 1.1 | [release/v1.1/hidDrawboard-v1.1.apk](release/v1.1/hidDrawboard-v1.1.apk) | 重构后首次由 TouchDemo 仓库构建的精简独立画板（约 104 KB）。 |
| v1.2 | 3 / 1.2 | [release/v1.2/TouchDemo-v1.2.apk](release/v1.2/TouchDemo-v1.2.apk) | 画板新增加速配置页（硬件加速开关、轨迹预测强度关闭 / 弱 / 中 / 强、预测轨迹标识开关）；「加速」按钮改为弹出配置页；预测轨迹改为实心笔迹；共享画板代码同步更新。 |
| v1.2 | 3 / 1.2 | [release/v1.2/hidDrawboard-v1.2.apk](release/v1.2/hidDrawboard-v1.2.apk) | 精简独立画板 v1.2，含加速配置页与实心预测笔迹。 |
| v1.3 | 4 / 1.3 | [release/v1.3/TouchDemo-v1.3.apk](release/v1.3/TouchDemo-v1.3.apk) | 画板新增「网格29×29」画布（从左/上边线到右/下边线共 29 条线，左侧标行号 0–28、底部标列号 0–28，不显示格内数字）；视频进度条支持 HID 触点拖动定位；PPT 移除居中弹窗提示、每页底部居中显示页码；补充存储权限以读取系统目录视频（`/sdcard/A_JCYAO` 等）。 |
| v1.3 | 4 / 1.3 | [release/v1.3/hidDrawboard-v1.3.apk](release/v1.3/hidDrawboard-v1.3.apk) | 精简独立画板 v1.3，新增「网格29×29」画布（29 条线 + 左侧行号 / 底部列号）。 |

发布新版本时：

1. 更新 `TouchDemo/app/build.gradle` 与 `TouchDemo/app-board/build.gradle` 中的 `versionCode` 与 `versionName`；
2. 构建 APK 并复制为 `release/v<版本>/TouchDemo-v<版本>.apk` 与 `release/v<版本>/hidDrawboard-v<版本>.apk`；
3. 更新本文件「版本发布」表格与图片，提交并推送到远程仓库。

## 目录结构

```
TouchDemo/                         Android 多模块工程
  settings.gradle                  include ':core', ':board', ':app', ':app-board'
  core/                            共享库：HID 读取、报文解析、设备识别、统一返回按钮、调试注入
  board/                           共享库：画板（BoardActivity / DrawView / Stroke / CanvasStyle）
  app/                             综合演示应用（cn.readpad.touchdemo）
    MainActivity.java              主页（2×2 功能卡片）
    game/                          游戏模块（打地鼠 / 拼音闯关 / 数学天平）
    video/                         视频控制模块
    ppt/                           PPT 控制模块
  app-board/                       精简独立画板壳应用（cn.readpad.whiteboard，仅依赖 core + board）
docs/
  images/                          README 展示示意图
  make_readme_imgs.py              示意图生成脚本（Python + Pillow）
release/
  v1.0/                            首个正式发布版本安装包
  v1.1/TouchDemo-v1.1.apk          v1.1 综合演示安装包
  v1.1/hidDrawboard-v1.1.apk       v1.1 精简独立画板安装包
  v1.2/TouchDemo-v1.2.apk          v1.2 综合演示安装包
  v1.2/hidDrawboard-v1.2.apk       v1.2 精简独立画板安装包
  v1.3/TouchDemo-v1.3.apk          v1.3 综合演示安装包
  v1.3/hidDrawboard-v1.3.apk       v1.3 精简独立画板安装包
```
