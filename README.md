# YASS-X 0.2.1 · 截图

[![构建状态](https://img.shields.io/github/actions/workflow/status/azip52/YASS-X/android.yml?branch=main&label=Build%20YASS-X&logo=github)](https://github.com/azip52/YASS-X/actions/workflows/android.yml)
![Powered by GPT-6.3-Astra](https://img.shields.io/badge/Powered%20by-GPT--6.3--Astra-202938)
![Xposed API 101](https://img.shields.io/badge/Xposed-API%20101-007ec6)
![Android 17 · API 37](https://img.shields.io/badge/Android-17%20%28API%2037%29-3c9b44?logo=android)
![Android SDK target 36](https://img.shields.io/badge/Android%20SDK-target%2036-82b600?logo=android)

> **由 GPT-6.3-Astra 开发**

**[下载已验证的 0.2.1 测试 APK（GitHub Actions #11）](https://github.com/azip52/YASS-X/actions/runs/52498611576)** · 仅通过 Actions 构建产物分发，不提供 GitHub Releases。

YASS-X 是 *Yet Another Screenshot Xposed* 的缩写，安装后显示为「截图」。同时按下**电源键和音量下键**，在系统截图操作条点最右侧的**双箭头**，当前页面就会自动滚动。你可以留在原应用，等长图保存后再从通知打开。

![Pixel 11 Pro XL 实机操作条，从左到右依次为分享、编辑、长截图](docs/screenshot-actions.png)

## 安装前确认

- **系统截图适配已在 Pixel 11 Pro XL、Android 17（API 37）上验证。** 其他 ROM 的 SystemUI 可能使用不同的截图接口。APK 的最低安装版本为 Android 16（API 36），编译和目标 SDK 均为 36。SystemUI 模块只在 API 37 加载。
- 首页的网页捕获和选图拼接可在 API 36 及以上独立使用。
- 手机已取得 Root 权限，并安装支持现代 Xposed 模块的框架，如 Vector 或兼容的 LSPosed 版本。[Vector](https://github.com/JingMatrix/Vector)

## 下载与启用

1. 登录 GitHub，打开上方的构建页面，在 **Artifacts** 中下载 **YASS-X-debug**。解压 ZIP，安装其中的 `app-debug.apk`。如果这次运行的产物已过期，可查看 `main` 上较新的成功构建。[构建列表](https://github.com/azip52/YASS-X/actions/workflows/android.yml?query=branch%3Amain)
2. 打开一次「截图」。请允许通知，以便从完成通知打开图片。关闭通知时，成功生成的图片仍会写入相册。
3. 在 Vector 中启用「截图」，勾选**系统界面**（`com.android.systemui`），应用更改并**重启手机**。
4. 打开系统设置等可滚动页面，按一次截图组合键。在原有的分享和编辑按钮旁，应能看到上图的双箭头。

Actions 提供测试签名 APK。不同构建的签名可能不同，普通设备升级时会执行 Android 的签名一致性检查。

## 截一张长图

1. 先把想保留的内容滚到屏幕上，按**电源键 + 音量下键**。系统先保存这一屏，普通截图可直接保留。
2. 点**双箭头**开始长截图。模块使用固定的快速滚动手势逐屏采集，也能处理自行绘制并响应滑动的页面。
3. 滚到底会自动收尾，也可以随时点右上角的**结束**。采集到至少两张不同画面后，应用在后台拼接，将 PNG 保存到系统相册的 `Pictures/Screenshots/`。长图保存成功后，应用会删除这次组合键生成的原图。没有取得后续画面或拼接保存失败时，原图保留。
4. 点**长截图已保存**通知查看这张图。如果通知提示检查接缝，可以在看图工具中放大查看。

## 首页工具与打开方式

| 想做什么 | 怎么操作 |
| --- | --- |
| 捕获网页 | 点**捕获网页**，输入 HTTPS 地址或搜索词。页面加载后直接点**截图并保存**可从顶部截取整页。只截一段时，在段首点**设为起点**，向下滚到段尾，再保存到当前可见区域底部。 |
| 拼接已有截图 | 点**选择图像**，按阅读顺序选至少两张有重叠的图片，确认后等待保存通知。 |
| 更换截图编辑器 | 点首页右上角齿轮，在**截图编辑器**中填写包名和 Activity。下次通过组合键截图后，点操作条的铅笔即可使用该编辑器。 |
| 更换通知看图工具 | 在**通知看图工具**中填写另一组包名和 Activity。通知在点开时读取这个设置，因此已经发出的通知也会采用新选择。 |

两组设置分别保存，每组的两个字段都留空即可使用系统默认。比如测试机上的 Google 相册编辑器，包名为 `com.google.android.apps.photos`，Activity 为 `.editor.intents.EditActivity`。

## 参考代码与许可证

- **拼接算法**来自 WhiteYun Screenshot contributors 维护的「白云截屏」。本项目从 `azip52/whiteyun-screenshot-xposed@6442858` 移植了重叠匹配、接缝选择和流式 PNG 输出。[白云截屏上游](https://github.com/touensan/whiteyun-screenshot) · [匹配与接缝源码](https://github.com/azip52/whiteyun-screenshot-xposed/blob/64428589272f5cad051bc00354a04ae76919ea9f/app/src/main/java/com/whiteyun/screenshot/LongScreenshotStitcher.java) · [流式拼接源码](https://github.com/azip52/whiteyun-screenshot-xposed/blob/64428589272f5cad051bc00354a04ae76919ea9f/app/src/main/java/com/whiteyun/screenshot/StreamingLongScreenshotStitcher.java)
- **自动滚动手势**参考白云截屏 v1.8.0 的主拖动距离和低速释放尾段。YASS-X 在 SystemUI 中实现手势投递和逐帧采集。[上游变更](https://github.com/touensan/whiteyun-screenshot/commit/d624821fcdd030a2dd6371fecfc165f0a1dde3e9)
- **PNGJ 2.1.0** 由 Hernán J. González 开发，用于流式写出 PNG，采用 Apache License 2.0。[PNGJ](https://github.com/leonbloy/pngj) · [随 APK 分发的许可说明](app/src/main/assets/third_party_licenses/pngj-2.1.0.txt)

YASS-X 继续采用 **MIT 许可证**，保留白云截屏贡献者的版权声明。[LICENSE](LICENSE) · [开发交接与真机验收记录](HANDOFF.md)
