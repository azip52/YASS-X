# YASS-X 开发交接

**开发基线为 0.2.1（versionCode 30）**。应用名「截图」，包名 `com.whiteyun.screenshot`。本轮验收使用 Pixel 11 Pro XL、Android 17 / API 37、构建号 `CP4A.261205.008.B2`、Vector。组合键通过 ADB 输入，SystemUI 实际报告来源为 1。编辑器和看图工具在验收后均恢复留空。[用户指南](README.md) · [已验收源码 3d31d78](https://github.com/azip52/YASS-X/tree/3d31d7865a511b3ea0b4aa72bbe48dd80d0922a0) · [Actions #11](https://github.com/azip52/YASS-X/actions/runs/52498611576)

## 产品约定

- 普通组合键截图仍由系统保存。操作条保留分享、编辑，并在这一来源上提供一个原生双箭头。用户点双箭头才开始自动滚屏，固定使用速度模式。用户已选定 Pixel 原生按钮样式，图标、尺寸、布局和按压反馈均交给 SystemUI 绘制。[实机操作条](docs/screenshot-actions.png)
- 首页是白色的单页工具入口，主操作只有「捕获网页」和「选择图像」。右上角齿轮配置独立的编辑器和通知查看器。成功结果直接进相册，用户留在原应用。旧版历史、草稿、内置编辑器及其数据迁移均已退出产品范围。
- 长截图使用系统截图服务的逐帧结果。Android Scroll Capture、MediaProjection 录屏授权、无障碍服务、应用悬浮窗权限和快捷磁贴均不属于这条流程。「结束」控件由 SystemUI 的截图窗口承载。

## 从哪里改

| 要改的行为 | 代码入口 |
| --- | --- |
| 模块加载、作用域、组合键来源与编辑器分发 | [API 101 入口与作用域](app/src/main/resources/META-INF/xposed)、[SystemUiModule](app/src/main/java/com/whiteyun/screenshot/SystemUiModule.java) |
| 原生双箭头、截图服务绑定、手势、取帧与结束控件 | [PixelLongCapture](app/src/main/java/com/whiteyun/screenshot/PixelLongCapture.java) |
| 跨进程写入采集帧、后台任务、写入相册 | [CaptureFramesProvider](app/src/main/java/com/whiteyun/screenshot/CaptureFramesProvider.java)、[ImageJobService](app/src/main/java/com/whiteyun/screenshot/ImageJobService.java)、[Album](app/src/main/java/com/whiteyun/screenshot/Album.java) |
| 判断重复画面、计算重叠与接缝、输出 PNG | [LongScreenshotStitcher](app/src/main/java/com/whiteyun/screenshot/LongScreenshotStitcher.java)、[StreamingLongScreenshotStitcher](app/src/main/java/com/whiteyun/screenshot/StreamingLongScreenshotStitcher.java) |
| 首页、选图顺序、设置对话框、WebView 捕获 | [MainActivity](app/src/main/java/com/whiteyun/screenshot/MainActivity.java)、[Ui](app/src/main/java/com/whiteyun/screenshot/Ui.java)、[WebCaptureActivity](app/src/main/java/com/whiteyun/screenshot/WebCaptureActivity.java) |
| 实际可用的 Activity、编辑设置读取、通知点击 | [Targets](app/src/main/java/com/whiteyun/screenshot/Targets.java)、[EditorSettingsProvider](app/src/main/java/com/whiteyun/screenshot/EditorSettingsProvider.java)、[ViewResultActivity](app/src/main/java/com/whiteyun/screenshot/ViewResultActivity.java) |

### SystemUI 到相册

1. **识别本次截图。** Vector 的作用域选 `com.android.systemui`，此 ROM 的服务实际运行在 `com.android.systemui:screenshot`。编辑分发将 `source == 1` 且属于当前用户的保存结果与 URI 关联。Pixel 导出时可带用户前缀，启动编辑器前会去掉它。匹配最终的 `ACTION_EDIT` Intent 后才替换组件，保留原图、extras 和 URI 授权。其他来源沿用系统动作。
2. **建立会话。** `PixelLongCapture` 挂接 `ScreenshotController.handleScreenshot`，将 `ic_screenshot_scroll` 和点击动作交给 `ScreenshotShelfViewBinder.updateActions`。开始时核对截图策略给出的任务 ID、前台组件、用户、默认显示器和全屏状态。如果组件名不同，使用 PackageManager 核对 Activity 别名指向的实际组件。后续帧也须属于原任务。后续帧向 `TakeScreenshotService` 发起独立请求，以各自的回复 Messenger 关联，使用系统策略处理后的位图。切换前台任务、旋转或锁屏会触发会话检查。
3. **保持服务存活。** 点双箭头时，`holdNativeRequest()` 暂持发起截图的原生完成回调，使系统进程的服务绑定持续到长截图结束。正常收尾由 `completeNativeRequest()` 发送完成消息。启动失败或被另一原生截图接替时，检查 `returnCallbackToShelf()` 归还回调的路径。只从截图进程自绑定曾导致该进程被缓存，「结束」按钮出现 ANR。
4. **滚动与停机。** 首帧取自组合键截图。在屏宽中点按下，纵坐标从 `0.78H` 在 280 ms 内移至 `0.50H`，再用 320 ms 同向移动 **12 个物理像素**才抬手。整段沿用同一个按下时间，输入限定到原应用 UID。滚后等待 320 ms，隐藏「结束」，再等 180 ms 取帧。以相邻画面去重判断停止，起步遇阻可反向重试两次。反向帧在拼接前倒序。每次采集上限 48 帧，有至少两帧才提交拼接。
5. **保存与通知。** 帧暂存于应用私有的 `files/image-jobs/<UUID>/`。`capturing` 标识采集中，原子改名生成的 `request.json` 表示已入队，失败可转为 `retry.json`。冷启动扫描已入队任务。MediaStore 以任务 UUID 命名，写完才发布到 `Pictures/Screenshots/`。系统截图导出回调按同一个 ScreenshotData 关联原图 URI。收集到至少两帧才用显式服务 Intent 传入该 URI 的单项写授权；服务将 URI 与任务一起保存并尝试持久化授权。成品发布后只删除这条原图，再释放授权并清理临时帧。删除失败保留成品并在通知中提示。选图和网页任务不走删除流程。每条完成通知绑定本图 URI，点开时才读取查看器设置。帧写入、后台服务和编辑设置读取的跨应用权限见 [AndroidManifest.xml](app/src/main/AndroidManifest.xml)。

## 构建与验收记录

下表按首次出现证据的版本记录。全部 APK 均由 Actions 生成测试签名并用 `adb install -r` 安装过。

| 版本与提交 | 发现与修复 | 真机证据 |
| --- | --- | --- |
| 0.1.0 · [f71be08](https://github.com/azip52/YASS-X/commit/f71be082d1c0d54758187b554bc25aa8eae15074) · [#1](https://github.com/azip52/YASS-X/actions/runs/52488255359) | 从空仓库接入首页、相册、队列、拼接内核和首版 Pixel 适配。 | 网页直接输出 1080 × 2011 PNG。系统选图器选两张 480 × 800、重叠 400 行的图，合并后 480 × 1200，解码像素与原图完全一致。 |
| 0.1.1 · [bf2cfa5](https://github.com/azip52/YASS-X/commit/bf2cfa578702aabf1ed5c6c21b01583d34478fec) · [#2](https://github.com/azip52/YASS-X/actions/runs/52489303944) | Files 预览 Activity 的别名由系统动态启用。设置框改用 PackageManager 的实际解析结果。启动首页时申请完成通知权限。 | 配置经冷启动保留，已入队任务恢复。通知分别通过默认 Google 相册和指定的 Files 打开对应 URI。 |
| 0.1.2 · [af4e9ec](https://github.com/azip52/YASS-X/commit/af4e9ec12c048d888e73faad66515a170aacd72c) · [#3](https://github.com/azip52/YASS-X/actions/runs/52490066433) | 框架已启用但没有按钮。发现 Pixel 将截图迁入独立进程，补上进程匹配。 | 系统设置页自动到底，6 帧合成 1080 × 4852；点通知进入 Files，图片 URI 一致。 |
| 0.1.3 · [d8fd3c5](https://github.com/azip52/YASS-X/commit/d8fd3c5e99d52b6bf384b0c536d4dc2168147b68) · [#4](https://github.com/azip52/YASS-X/actions/runs/52490747633) | 统一保存 URI 和启动 URI 的用户前缀，在最终 Intent 处分发编辑。符合条件的组合键截图使用单一长截图入口。 | 点铅笔直接进入配置的 Google 相册编辑 Activity。Chrome 自绘 Canvas 页面记录到 602 ms 手势和 12 px 尾段，持续采集时暴露截图进程被缓存的问题。 |
| 0.1.4 · [fdcbb83](https://github.com/azip52/YASS-X/commit/fdcbb8396e9982606b7e9d09c09af2a82790e84a) · [#5](https://github.com/azip52/YASS-X/actions/runs/52491832219) | 将原生截图服务绑定延续到滚动会话结束。 | 自绘页关闭文档滚动，仅响应指针重绘。超过 12 秒后点「结束」，9 帧合成 1080 × 5893。对照 SysRq 截图来源为 7，编辑进入 Pixel 自带编辑器。 |
| 0.1.5 · [a843592](https://github.com/azip52/YASS-X/commit/a843592c0cf29ab2cda21d400105dcc6713d481e) · [#6](https://github.com/azip52/YASS-X/actions/runs/52492301084) | 采用 Pixel 原生动作模型绘制长截图按钮。 | 分享、编辑、长截图的点击区域均为 117 × 117 px。点双箭头后，6 帧合成 1080 × 5042。通知发出后清空查看器设置，再点该通知，Google 相册打开原图。 |
| 0.2.0 · [67342fb](https://github.com/azip52/YASS-X/commit/67342fb31bdf2e7d7985d619bb1ee050935b84a3) · [#10](https://github.com/azip52/YASS-X/actions/runs/52497739049) | 迁移到 libxposed API 101、限定 SDK 范围、识别 Activity 别名并按 URI 清理原图。 | 升级并重启后，截图进程加载 API 101。原故障页面取得首帧，切换任务后停止并保留原图。系统设置自动到底，5 帧合成 1080 × 4852，删除本次原图，相邻普通截图保留。 |
| 0.2.1 · [3d31d78](https://github.com/azip52/YASS-X/commit/3d31d7865a511b3ea0b4aa72bbe48dd80d0922a0) · [#11](https://github.com/azip52/YASS-X/actions/runs/52498611576) | 在首帧记录前台 Activity，支持策略返回任务入口的子页面。 | 「所有应用」页手动结束，4 帧合成 1080 × 4239；系统设置自动到底，6 帧合成 1080 × 6438。两次只删除各自的原图。编辑进入配置的 Google 相册，完成通知分别在指定的 Files 和默认 Google 相册打开对应成品。 |

## 开发、构建与安装

- **分支与网络**　所有改动直接提交 `main`。本地做代码修改和校验，构建交给 GitHub Actions。本机访问 GitHub 遇到网络问题时，可按命令使用 `git -c http.proxy=socks5h://127.0.0.1:7890 …`。
- **构建配置**　JDK 17、Gradle 8.11.1、AGP 8.10.1，`minSdk/compileSdk/targetSdk 36`。现代 libxposed API 101.0.1 的类只用于编译。APK 通过 `META-INF/xposed/` 声明入口和 SystemUI 静态作用域。模块在 `onPackageReady` 核对 API 37、包名和进程名后注册拦截器。工作流在 `main` 推送后运行 `:app:assembleDebug` 并上传 `YASS-X-debug`。[应用配置](app/build.gradle) · [工作流](.github/workflows/android.yml)
- **产物溯源**　每次 APK 构建都按提交 SHA 找对应运行，核对分支、成功状态和压缩包摘要，解压后安装到 ADB 测试机。这台测试机已调整为允许不同测试签名覆盖安装。0.2.1 的 Actions artifact ID 为 `18135536697`，ZIP 的 SHA-256 为 `41805670cf236fe95048116f2ae41b008bc6dd3ef0dc7c3e0ab9905c05099e3f`，解压后 APK 的 SHA-256 为 `59539b65bef01d55767cc13c732fff5c4819d5e8a3c3d6d996ba3661bc7b6fe9`。

在已解压 APK 的目录内运行以下 PowerShell 命令。涉及 SystemUI 的改动，安装后在 Vector 确认「截图」已启用、作用域已勾选「系统界面」，重启手机并解锁，再做组合键验收。模块 APK 安装成功和宿主已加载新代码是两个检查点。

```powershell
adb devices -l
$serial = Read-Host '输入本次测试机序列号'
Get-FileHash -Algorithm SHA256 .\app-debug.apk
adb -s $serial install -r .\app-debug.apk
adb -s $serial shell dumpsys package com.whiteyun.screenshot | Select-String 'versionCode=|versionName='
```

重启后，在系统设置页复现组合键，点操作条上的双箭头，再检查本次会话。下面的任务目录命令适用于 Actions 提供的 debug 包。

```powershell
adb -s $serial shell am start -a android.settings.SETTINGS
adb -s $serial shell input keycombination -t 350 KEYCODE_VOLUME_DOWN KEYCODE_POWER
adb -s $serial shell pidof com.android.systemui:screenshot
adb -s $serial logcat -b all -d -s 'YASS-X:I' | Select-Object -Last 40
adb -s $serial shell run-as com.whiteyun.screenshot ls -R files/image-jobs
```

## 前台组件误判

测试机的 `PolicyRequestProcessor` 使用启动 Activity 的别名，同一前台任务的 `RunningTaskInfo.topActivity` 返回该别名指向的实际组件。0.1.5 在用户点击双箭头后直接比较组件名，抛出 `Foreground changed`，尚未写入首帧。0.2.0 解析 Activity 别名，仍会拒绝任务、用户或实际组件变化。

在系统设置的子页面，策略还可能返回任务的启动组件。0.2.1 在收到首帧时核对任务 ID、显示器、所属应用和组件关系，同时记住真正位于前台的 Activity。点击双箭头及之后的手势都必须仍处于该任务和该 Activity。

### 0.2.1 真机复核

- **失败和重试**　仅在专门创建的 debug 采集任务中备份首帧，并将临时帧换为无效 PNG。任务进入 `retry.json` 后，MediaStore 中仍有原图。恢复测试帧并点失败通知重试，1080 × 3955 成品发布后原图才消失，私有任务目录清空。
- **前台和手动停止**　从出现过误判的别名入口进入后成功取得首帧，此时切换任务会停止，保留该张普通截图。一次 ADB 点「结束」与模拟拖动重合，系统拒绝继续向其他 UID 投递输入，已有四帧正常保存。后续调试应同时核对日志、成品与请求回调。
- **首页和配置**　两个首页按钮分别打开网页捕获页和系统选图器。临时编辑器和查看器配置已恢复留空。当前实机为 API 37；API 36 的独立首页与模块跳过行为仅做了源码和 APK 配置校验。

## 下一轮回归

| 场景 | 操作与判据 |
| --- | --- |
| ROM 升级后按钮消失 | 核对实际截图进程、`Pixel long screenshot hooks installed` 和 `SystemUI screenshot source=1`。已有记录中，资源类加载器也可能单独报告 `Unsupported SystemUI screenshot adapter`。结合实际进程、加载成功日志及可点按的双箭头判断。 |
| 修改滚动或宿主生命周期 | 在系统设置页自动到底，再用禁止文档滚动、按指针位移重绘的 Canvas 页面持续采集超过 12 秒并点「结束」。检查原应用仍可操作、成品可读、只收到本任务的一条完成通知。若「结束」无响应，在采集期间用 `dumpsys activity services com.android.systemui/.screenshot.TakeScreenshotService` 核对系统进程的绑定。 |
| 修改算法、队列或打开方式 | 从一张 480 × 1200 的非重复图裁出前 800 行和后 800 行，按顺序选图，逐像素比较成品。用两条不同图片的通知，修改查看器后逆序点开，核对 Activity、URI 和只读授权；清空两组配置后复测默认行为。 |
| 尚待真机验证 | 实体按键由人按下和最近任务入口尚缺独立记录。横屏、锁屏、工作资料、受保护窗口与存储写入失败需逐项验证。记录来源、停止位置、关联的任务和最终相册内容。其他设备或 ROM 需重新核对 SystemUI 私有接口。 |

## 上游与许可

- 移植基线为白云截屏 1.8.1、`azip52/whiteyun-screenshot-xposed@6442858`。对照该提交，两个拼接类仅将文本资源入口 `WhiteYunScreenshotApp` 改为 `ScreenshotApp`。工程还沿用该基线的 Gradle Wrapper。网页捕获参考上游 WebView 区域绘制流程，YASS-X 自行接入后台保存。[基线源码](https://github.com/azip52/whiteyun-screenshot-xposed/tree/64428589272f5cad051bc00354a04ae76919ea9f) · [上游网页工具](https://github.com/azip52/whiteyun-screenshot-xposed/blob/64428589272f5cad051bc00354a04ae76919ea9f/app/src/main/java/com/whiteyun/screenshot/WebPageCaptureActivity.java)
- 手势演变可追溯到白云截屏 v1.7.9 的低速释放尾段，以及 v1.8.0 恢复到屏高 28% 的主拖动。SystemUI 取帧、定向输入和原生操作条是本项目的实现。[v1.7.9 变更](https://github.com/touensan/whiteyun-screenshot/commit/fec2b9c208d265724ab34241a6d73195cfcebba2) · [v1.8.0 变更](https://github.com/touensan/whiteyun-screenshot/commit/d624821fcdd030a2dd6371fecfc165f0a1dde3e9)
- 项目沿用 MIT，原样保留 `Copyright (c) 2026 WhiteYun Screenshot contributors`。PNGJ 2.1.0 采用 Apache License 2.0，发行时随 APK 保留其许可说明。[项目许可证](LICENSE) · [PNGJ 许可](app/src/main/assets/third_party_licenses/pngj-2.1.0.txt)
