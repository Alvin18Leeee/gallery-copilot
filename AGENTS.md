# Gallery Copilot 开发规范

本仓库是使用 Kotlin、Jetpack Compose 和 MediaStore 的 Android 应用，支持 Android 11 及以上。

## 分支与合并

1. 开始开发新功能或修复缺陷前，先执行 `git switch main`，再执行 `git pull --ff-only origin main`。确认更新成功后，从 `main` 创建短期分支。新功能使用 `feat/<名称>`，修复使用 `fix/<名称>`。名称应简短并反映改动，例如 `feat/photo-filter` 和 `fix/thumbnail-crash`。前缀后的名称只用一层。
2. 发起 PR 前，先向用户说明源分支、目标分支、改动范围和验证结果，并取得用户的明确确认。草稿 PR 同样需要确认。确认后，确保源分支已推送，再向 `main` 发起 PR，说明改动原因、用户可见影响和验证结果。按 GitHub 显示的审阅要求处理讨论及审批。
3. 合并前必须通过 **Android CI** 的 `build` 检查。按 GitHub 提示更新源分支后，等待新的检查结果。所有进入 `main` 的改动都必须通过 PR，管理员也必须遵守。禁止直接推送或强推 `main`。
4. 发起 PR 后切回本地 `main`（`git switch main`）。如果工作区还有未提交的改动，先保留这些改动，再切换分支。
5. PR 合并后，由 GitHub 自动删除本仓库中符合删除条件的远程源分支。本地源分支确认不再需要后可清理。

仓库仅保留 `main` 作为长期分支。GitHub 将本仓库的远程分支创建限制为 `feat/*` 和 `fix/*`，并为 `main` 保留例外。

## 改动与验证

- 开工前检查工作区状态，保留已有改动。提交前检查暂存差异，只纳入当前任务相关的文件。复用已有的 Kotlin 和 Compose 实现，新增逻辑遵循相邻代码的结构和命名。
- 使用仓库的 Gradle Wrapper、JDK 21、Android SDK Platform 37 和 Build Tools 37.0.0。提交 PR 前运行与 CI 对应的单元测试、Lint 和构建。

  ```powershell
  .\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
  ```

  macOS 和 Linux 使用 `./gradlew` 运行相同任务。检查命令以 [Android CI 工作流](.github/workflows/android.yml) 为准。

- 修改相册权限、整理进度、系统收藏或回收站操作时，按改动范围进行真机验证。使用可丢弃的测试副本，并在 PR 中注明覆盖的 Android 版本、已验证场景和未验证场景。移入回收站必须经过 Android 系统确认。
- 改变用户可见行为、构建方式或发布步骤时，同步更新相关文档。提交和公开记录中不得包含签名密钥、访问令牌、真实相册内容或精确位置数据。

## 正式发布

通过 PR 更新 [应用版本](app/build.gradle.kts) 中的 `versionCode` 和 `versionName`。确认对应提交已进入 `main` 且 CI 通过后，由维护者推送与版本名一致的新 `vX.Y.Z` 标签。禁止移动或删除已发布标签。签名审批和发布后核验见[维护者发布检查](SECURITY.md#维护者发布检查)。
