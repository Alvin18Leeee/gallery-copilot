# <picture><source media="(prefers-color-scheme: dark)" srcset="branding/logo-dark.svg"><img src="branding/logo.svg" alt="Gallery Copilot" width="440"></picture>

[![Android CI](https://github.com/Alvin18Leeee/gallery-copilot/actions/workflows/android.yml/badge.svg)](https://github.com/Alvin18Leeee/gallery-copilot/actions/workflows/android.yml)

Android 11 及以上的本地照片整理工具。使用 Kotlin、Jetpack Compose 和 MediaStore，无需账号。照片整理可离线使用，系统地名服务可能联网。

[隐私政策](docs/privacy-policy.md) · [下载验证与安全报告](SECURITY.md) · [品牌使用政策](TRADEMARK.md)

## 官方发行渠道

[Alvin18Leeee](https://github.com/Alvin18Leeee) 目前仅通过 [GitHub Releases](https://github.com/Alvin18Leeee/gallery-copilot/releases/latest) 发布正式版，应用 ID 为 `app.gallerycopilot`。请下载 APK 安装，AAB 用于应用商店提交。调试版无法直接覆盖安装为正式版，卸载应用会清除本地整理进度。

正式版签名证书 SHA-256 为 `920CCE37A6AD7C8FB0D9EEF73012A6E7C8EC897DD75AD2A0954E2377A7ADDBB7`。可用 Android SDK 的 `apksigner verify --print-certs` 检查 APK 签名。

## 使用

1. 授权读取照片。Android 14 及以上可仅授权部分照片。
2. 在“全部照片”中选择来源相册。应用会记住所选相册，从后台返回或重新启动时会恢复选择。如果当前无法读取该相册，则显示“全部照片”。同名文件夹合并展示。照片按拍摄时间从新到旧排列，缺少拍摄时间时使用入库时间。
3. 左滑保留，上滑加入待清理。下滑或点击收藏按钮可切换系统收藏，操作后停留在当前照片，整理进度不变。已收藏时按钮高亮，再次下滑可取消收藏。右滑只撤销整理决定。
4. 打开右上角“待清理”，复核所有相册的候选照片。点按缩略图可撤回标记，照片会回到待整理队列。
5. 每次最多提交 200 张。只有通过 Android 系统确认才会移入回收站。取消时保留列表。回收站的保留期限和空间回收由系统管理。

长按进度条任意位置，进度条会逐渐变粗。进入调节模式时，手机会按系统设置提供触感反馈，方块变为圆点，当前照片逐渐模糊。左右拖动从当前进度开始，每次从起点出发都会忽略轻微抖动。浅灰色短线标出调节前的位置，拖回或越过短线时手机会轻振一次。拖入或移出屏幕中下方的取消区时会轻振一次。在区内松手直接取消，移出可继续调节。中间的缩略图是目标照片。拖动和确认期间主图保持模糊，完成或取消后恢复清晰。以手指横移速度为基准，默认速度为 1/8，上拉加速至 1/3，下拉减速至 1/32，继续下拉可降至 1/48 或更慢，方便逐张微调。左拖可重新整理，遇到待清理照片时可保留或移除标记。右拖可跳过照片，选择全部保留或全部加入待清理。松手后先预览结果。可以点「取消」，也可以再次长按进度条，从上次预览的位置继续调整，每次长按都有起步防抖。点「重新整理」或「跳过」按钮后，再选择「仅本次」或「下次也从这里继续」。仅本次跳转会在重新加载或切换相册时失效，待清理标记和逐张整理的决定仍会保存。任一步取消均不改变队列或标记。

点按「已整理」可选择「继续清理」跳过已处理照片，或「重新清理」清除当前相册的保留和待清理标记，从头整理。选择「全部照片」时作用于所有可访问照片。进度保存在应用私有目录，清除应用数据会重置。照片版本发生变化时需要重新整理。

## 图片预览与实况

轻点照片可全屏查看完整构图，双击可直接进入全屏并围绕点击位置放大。全屏时再次双击可恢复完整构图，放大后可单指拖动查看细节。双指放大也会进入沉浸观看，隐藏工具栏、照片信息、实况标签和系统栏。轻点、按返回键，或双指缩至原始比例并松手，均可回到整理界面。切换全屏时保留当前照片的地点查询和结果。待清理网格仍使用缩略图。

时间按手机时区显示到分钟，缺少拍摄时间时标注入库时间。授权读取照片位置后，应用优先查询当前照片，并按整理顺序预读后续最多 4 张照片的地点。最多同时预读 2 张，在内存中保留最近 24 条结果，切换相册或失去权限时清空。系统地名服务可能联网查询坐标，无法解析地名时显示经纬度。应用不请求设备实时位置。

支持在 XMP 中标记 MotionPhoto 或 MicroVideoOffset 且文件末尾附有 MP4 的实况照片。识别成功后左上角显示「实况 · 长按播放」。长按静音循环播放，松开即停止。实际播放取决于设备解码能力。暂不支持独立视频文件配对。移入回收站会影响整张实况照片。

## 本地构建

使用 JDK 21，Android SDK Platform 37 和 Build Tools 37.0.0。配置 JAVA_HOME 和 ANDROID_HOME 后运行

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

macOS 和 Linux 使用

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。也可在 Android Studio 中打开项目根目录。

默认构建使用 03A「镂影」品牌图形。若只使用 Apache 2.0 授权的项目资源，可执行 `./gradlew -PcommunityBranding=true assembleDebug`（Windows 使用 `.\gradlew.bat`），以 v0.3.21 的纸飞机图标构建。此开关仅替换图形，独立发行仍需自行配置应用名称、应用 ID 和签名。

## 持续集成

推送到 `main` 或提交拉取请求时，[Android CI](https://github.com/Alvin18Leeee/gallery-copilot/actions/workflows/android.yml) 会运行单元测试、Android Lint 和两种构建。也可在 Actions 页面手动运行。每次运行的报告和构建产物保留 7 天。

登录 GitHub 后，打开一次成功运行的详情页，在 Artifacts 下载 `gallery-copilot-apks` 并解压。

- `app-debug.apk` 可用于测试。不同构建的调试签名可能不同，无法保证覆盖安装。卸载会清除本地整理进度。
- `app-release-unsigned.apk` 未签名，不能直接安装。正式发布需另行签名，请勿提交密钥或密码。

## 发布正式版

维护者应先递增 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`，确认主分支通过 CI，再为对应提交推送与版本名一致的 `vX.Y.Z` 标签。Android Release 会测试并构建 APK 和 AAB，等待[维护者审批](SECURITY.md#维护者发布检查)后，在单独的运行器上签名、核验证书并发布 GitHub Release 和 `SHA256SUMS.txt`。不会自动提交应用商店。

签名使用 GitHub 的 `release` 环境，仅允许 `v*` 标签部署。环境密钥 `ANDROID_KEYSTORE_BASE64` 为 PKCS12 文件的 Base64 编码，`ANDROID_KEYSTORE_PASSWORD` 为密钥库和私钥共用的密码，别名为 `gallery-copilot`。自行发行的分支应使用独立的密钥和应用 ID，并更新工作流中的校验值。

## 真机验收建议

用专门的测试图片检查部分授权、撤销、切换相册、重启恢复和取消回收。确认清理时仅勾选可丢弃的测试副本，并在系统相册核对回收站和恢复结果。

## 许可证

Copyright 2026 Alvin18Leeee

本项目代码和 v0.3.21 的纸飞机图标采用 [Apache License 2.0](LICENSE)。03A「镂影」Logo、字标及应用图标单独授权，详见[品牌使用政策](TRADEMARK.md)和[视觉资产许可](branding/LICENSE.md)。第三方依赖遵循各自的许可证。
