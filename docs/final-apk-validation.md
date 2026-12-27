# 最终 APK 的本机验收

使用已签名的待交付 APK，在本机专用 Android 15（API 35）模拟器上检查安装和实际页面。先按[测试机准备说明](../scripts/README.md#核对-android-15-测试机)核对设备，保留同一 PowerShell 会话的 `$serial`、`$adb` 和工具路径。脚本要求所选包此前未安装，应在普通设备测试之前运行。若已有安装，另用干净的专用测试实例，保留已有应用数据。

## 安装和交互

示例读取[本地打包](release-process.md#核对待发布的文件)生成的 `$packageDir`。验收下载的 APK 时，换成该文件路径，并使用发布时独立记录的 SHA-256 和实际源码提交。下载文件自身算出的散列值只能用来比对。

```powershell
$info = Get-Content -Raw -Encoding UTF8 (Join-Path $packageDir 'BUILD-INFO.json') | ConvertFrom-Json
$apk = Join-Path $packageDir $info.file
$smokeDir = 'artifacts/smoke-' + (Get-Date -Format 'yyyyMMdd-HHmmss')
$smokeArgs = @(
    '--disposable', '--serial', $serial, '--package', $info.applicationId,
    '--apk', $apk, '--expected-sha256', $info.sha256,
    '--source-commit', $info.sourceCommit, '--output', $smokeDir
)
python scripts/device-smoke.py @smokeArgs
```

脚本比较待安装文件和设备上实际安装的 `base.apk`，记录版本信息。检查 `assertions.json` 中的各项断言、截图与清理状态，失败时结合 `adb-commands.json` 定位。应用的安装、启动、页面、待办和桌宠测试分别判定。请单独验证[语音与旅行交互](interaction-review.md#android-15-检查)、[深度休眠提醒](reminders.md#系统恢复验收)和[性能](performance-validation.md)。

## 覆盖升级

需要验证升级时，在同一轮执行前给 `$smokeArgs` 增加 `--baseline-apk` 和 `--baseline-sha256`，再运行一次脚本即可同时覆盖升级和新版本页面检查。基线需与待验收包具有相同应用 ID、相同签名及较低的 `versionCode`。

例如将基线的本机打包目录设为 `$baselineDir`，用以下命令替换上面的最后一行。

```powershell
$old = Get-Content -Raw -Encoding UTF8 (Join-Path $baselineDir 'BUILD-INFO.json') | ConvertFrom-Json
$smokeArgs += @('--baseline-apk', (Join-Path $baselineDir $old.file), '--baseline-sha256', $old.sha256)
python scripts/device-smoke.py @smokeArgs
```

脚本先在旧版界面创建测试事项，随后通过 `install -r` 覆盖安装并核对事项是否保留。仅检查签名无法验证数据迁移。每次运行使用新输出目录，结果与 APK 摘要留在本机。
