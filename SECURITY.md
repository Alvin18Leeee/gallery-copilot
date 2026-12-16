# 安全政策

请使用 [GitHub 私密安全报告](https://github.com/Alvin18Leeee/gallery-copilot/security/advisories/new) 提交疑似漏洞、越权访问、意外数据泄露或签名问题。说明受影响的版本、Android 版本、复现步骤和影响范围，尽量使用合成测试图片。请勿附带真实相册、精确坐标、密码、密钥库或访问令牌。

## 验证安装包

官方项目由 [Alvin18Leeee](https://github.com/Alvin18Leeee) 维护，当前唯一的正式发行渠道为 [GitHub Releases](https://github.com/Alvin18Leeee/gallery-copilot/releases)。应用 ID 为 `app.gallerycopilot`。Actions 调试构建和第三方镜像不属于正式发行渠道。

下载 APK 与同一版本的 `SHA256SUMS.txt`，核对对应文件的 SHA-256。以下命令以 v0.3.21 为例，在已将 Android SDK Build Tools 加入 PATH 的 PowerShell 中执行。

```powershell
Get-FileHash .\Gallery-Copilot-v0.3.21.apk -Algorithm SHA256
apksigner verify --print-certs .\Gallery-Copilot-v0.3.21.apk
```

签名验证必须成功，证书 SHA-256 应为

```text
920CCE37A6AD7C8FB0D9EEF73012A6E7C8EC897DD75AD2A0954E2377A7ADDBB7
```

文件哈希随版本变化，证书指纹用来核对签名身份。若验证失败，请暂停安装并报告下载来源和版本。

## 维护者发布检查

1. 发布前核对版本号、提交记录、工作流改动和 Android CI 结果。确认提交已进入 `main`，再推送新的 `vX.Y.Z` 标签。版本标签不可移动或删除。
2. 打开 [Android Release](https://github.com/Alvin18Leeee/gallery-copilot/actions/workflows/release.yml) 对应运行。在 **Review deployments** 中核对标签、提交和构建来源后，选择 `release` 审批。来源不明时拒绝部署。单人维护期间允许维护者审批自己发起的发布。
3. 签名任务使用独立运行器和环境密钥。发布后核对附件、校验文件和签名。不要把私钥、密钥库或密码放入代码、日志、缓存和构建产物。
