# 本机发布与版本保留

CuteDog 在本机完成构建、签名检查和 Android 15 验收。仓库保存可继续编辑的源码、模型、构建输入和测试基准。可安装文件只放到 [Releases](https://github.com/Hank-Zhang166/CuteDog/releases)，最多保留最近三个已发布版本的 APK，每版一份。

## 核对待发布的文件

1. 在对应源码提交上按[本机构建说明](../scripts/README.md)构建。检查 `app/build.gradle.kts` 的版本，覆盖升级沿用包名、签名证书并递增 `versionCode`。
2. 按照[安装与升级验收](final-apk-validation.md)检查待发布的同一份 APK。检查安装、升级保留、桌宠交互、旅行长图、语音边界及提醒恢复。记录测试环境、跳过的项目与失败原因。
3. 在本机使用 Android Build Tools 的 `aapt`、`apksigner` 核对实际 APK。下面的 PowerShell 命令会在本机生成副本和验签记录。先按构建说明配置环境，确认当前提交与构建使用的提交一致。

```powershell
$source = git rev-parse HEAD
$packageDir = 'artifacts/package-' + (Get-Date -Format 'yyyyMMdd-HHmmss')
python scripts/package-apk.py --source-commit $source --output $packageDir
if ($LASTEXITCODE -ne 0) { throw 'APK 验签或元信息检查失败' }
$info = Get-Content -Raw -Encoding UTF8 (Join-Path $packageDir 'BUILD-INFO.json') | ConvertFrom-Json
$info | Select-Object applicationId,versionName,versionCode,debuggable,signerCertificateSha256,sha256,bytes,sourceCommit,sourceDirty
```

`package-apk.py` 默认读取 `app/build/outputs/apk/debug/app-debug.apk`，也可通过 `--apk` 指定已签名文件。脚本只核验和复制文件。`sourceDirty` 为真时，先核对本地差异和构建来源。签名验证说明文件通过签名检查，源码提交仍须由构建者核对。预览版使用调试签名，发布说明中保留预览标识。请妥善保管已有证书与私钥，避免影响后续覆盖升级。

## 发布与轮换

- 用 `v<versionName>` 标记经过验收的源码提交。手动创建对应 Release，上传验过的 APK，文件名使用 `CuteDog-<versionName>.apk`。改名后再用 `Get-FileHash -Algorithm SHA256` 与本机记录核对。
- 在发布说明里写明版本、包名、签名延续情况、APK 字节数、SHA-256 及已验收范围。发布后在本机下载附件，比对文件摘要和证书指纹。只有下载核对通过后才轮换旧附件。
- 保留最新一版和前两版 APK。上架第四版时移除已超出范围的旧 APK，并同步更新首页链接。历史版本中的必要源工程独立保留，例如 [Live2D 基础工程](https://github.com/Hank-Zhang166/CuteDog/releases/download/v0.2.1-preview.4/CuteDog-Live2D-project.zip)。同一 Release 里有源工程时只处理过期 APK。
- 不把 APK、分片、单独的测试 APK、验收截图、日志、临时报告、个人配置或密钥纳入 Git 历史。程序输出在本机 `artifacts/` 或仓库外留存。

## 当前下载

| 预览版本 | 安装包 |
| --- | --- |
| 0.2.1-preview.14 | [下载 APK](https://github.com/Hank-Zhang166/CuteDog/releases/download/v0.2.1-preview.14/CuteDog-0.2.1-preview.14.apk) |
| 0.2.1-preview.13 | [下载 APK](https://github.com/Hank-Zhang166/CuteDog/releases/download/v0.2.1-preview.13/CuteDog-0.2.1-preview.13.apk) |
| 0.2.1-preview.12 | [下载 APK](https://github.com/Hank-Zhang166/CuteDog/releases/download/v0.2.1-preview.12/CuteDog-0.2.1-preview.12.apk) |

这三个版本的应用 ID 均为 `com.cutedog.app.motionpreview`。其中 preview.12 使用[原版源码](https://github.com/Hank-Zhang166/CuteDog/commit/0b70ede0c7003a46eb8b3ec571cee2d2057d9015)和原签名证书重新构建，文件摘要与当时的安装包不同。要测试旧版升级到新版，请在本机独立的 Android 15 模拟器中按版本从低到高安装，勿在个人手机上卸载或降级。
