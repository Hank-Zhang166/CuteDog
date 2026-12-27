# 本机构建与测试

从仓库根目录执行。所有设备测试都在本机专用 Android 15（API 35）模拟器上运行。用一台可丢弃测试机，避开个人手机、真实聊天和个人相册。构建与验收的输出留在本机。

## Windows 工具链

项目使用 JDK 17、Gradle Wrapper 8.11.1、Android Gradle Plugin 8.9.2、Kotlin 与 Compose 编译插件 2.1.20。准备 Android SDK Platform 35、Build-Tools 35.0.0、Platform-Tools、Emulator、API 35 系统镜像，以及 Git 和 Python 3.11 或更新版本。默认语音来自豆包，构建不需要本地语音模型。

在 PowerShell 设置当前进程的环境变量。以下是维护机的路径，其他机器按实际安装位置调整。若已有 `local.properties`，确认 `sdk.dir` 指向同一 SDK。

```powershell
$env:JAVA_HOME = 'C:\tools\jdk17\jdk-17.0.2'
$env:ANDROID_HOME = 'C:\tools\android-sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
python -m pip install -r scripts/artwork-requirements.txt
```

## 构建预览版

[预览配置](../tools/preview/motion-preview.gradle)同时调整应用 ID、显示名和测试目标。首次构建或依赖缓存不完整时去掉 `--offline`。下面的内存和 Kotlin 参数适用于本机，避免额外启动 Kotlin 编译守护进程。

```powershell
.\gradlew.bat --offline --no-daemon --max-workers=3 -I tools/preview/motion-preview.gradle `
  '-Pkotlin.incremental=false' '-Pkotlin.compiler.execution.strategy=in-process' `
  '-Dorg.gradle.jvmargs=-Xmx2450m -Dfile.encoding=UTF-8' `
  :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
if ($LASTEXITCODE -ne 0) { throw '构建或静态检查失败，请查看本机输出' }
```

| 输出 | 位置或用途 |
| --- | --- |
| 应用 APK | `app/build/outputs/apk/debug/app-debug.apk`，包名 `com.cutedog.app.motionpreview` |
| 测试 APK | `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`，仅供配套设备测试 |
| 单元测试与 Lint | `app/build/test-results/testDebugUnitTest/` 和 `app/build/reports/` |
| 本机打包与签名检查 | [发布说明](../docs/release-process.md) |

省略 `-I tools/preview/motion-preview.gradle` 会构建默认包 `com.cutedog.app`。两种配置共用输出路径。切换配置前请将待验收的应用 APK 和测试 APK 成对保存在本机单独目录。

## 核对 Android 15 测试机

先列出现有 AVD 和连接状态。复用已启动的专用 `CuteDog_API35`。如需独立验证最终 APK 的首次安装，请先阅读[安装与升级验收](../docs/final-apk-validation.md)，在空白测试机上做这一步。

```powershell
& $emulator -list-avds
& $adb devices
```

仅在该 AVD 尚未运行时启动它，等待 Android 完成开机。

```powershell
Start-Process -FilePath $emulator -WindowStyle Hidden -ArgumentList @(
    '-avd', 'CuteDog_API35', '-no-snapshot', '-no-snapstorage', '-feature', '-QuickbootFileBacked'
)
```

测试前只连接一台模拟器。以下检查会取得实际序列号，拒绝其他设备、错误 AVD、非 API 35 系统和未完成开机的实例。

```powershell
$devices = @(& $adb devices | Where-Object { $_ -and $_ -notmatch '^List of devices attached' })
if ($devices.Count -ne 1 -or $devices[0] -notmatch '^emulator-\d+\s+device\b') { throw '请检查设备连接' }
$serial = ($devices[0] -split '\s+')[0]
$avd = & $adb -s $serial emu avd name | Select-Object -First 1
$api = & $adb -s $serial shell getprop ro.build.version.sdk
$boot = & $adb -s $serial shell getprop sys.boot_completed
if ($avd -ne 'CuteDog_API35' -or $api -ne '35' -or $boot -ne '1') { throw '测试机尚未就绪' }
$env:ANDROID_SERIAL = $serial
```

## 运行测试

预览版可以单独检查旅行计划。下例只在上一步核对过的可丢弃模拟器使用，安装两个同批次 APK 并运行真实的页面、存储与长图导出测试。先检查每条安装命令返回 `Success`，再看测试输出中是否有失败或跳过。

```powershell
& $adb -s $serial install -r -t app/build/outputs/apk/debug/app-debug.apk
& $adb -s $serial install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
& $adb -s $serial shell am instrument -w -e cuteDogDisposable true `
  -e class com.cutedog.app.life.TripFlowTest `
  com.cutedog.app.motionpreview.test/androidx.test.runner.AndroidJUnitRunner
```

默认包的整套设备测试使用本机 Bash、Python 3 和可访问同一模拟器的 `adb`。可从已配置环境的 PowerShell 启动 Git Bash。Windows 版脚本调用 `python` 和 `gradlew.bat`，其他本机 Bash 环境使用 `python3` 和 `./gradlew`。每次选择新的输出目录。

```bash
bash scripts/run-device-validation.sh --disposable --output "artifacts/api35-$(date +%Y%m%d-%H%M%S)"
```

- `run-device-tests.sh` 分开执行已授权和已拒绝权限的测试，保留两阶段结果。撤销授权可能终止进程，两阶段之间由宿主机切换权限。
- `run-device-validation.sh` 组合上述测试与[悬浮生命周期及性能观测](../docs/performance-validation.md)。查看本轮 `summary.json`、`tested-apks.json` 和 `validation-outcomes.json`，分别确认实际包名、两个授权阶段、跳过原因和性能状态。
- [系统恢复验证](../docs/reminders.md#系统恢复验收)会触发深度休眠、进程回收、重启和时区变化。独占模拟器运行，避免与其他测试重叠。
- [动作资源重建](../docs/cubism-motion.md)和[可选的旧版语音构建](../docs/offline-pet-speech.md)均有独立说明。

所有本机检查结束后，仅在本次自行启动了该模拟器的情况下，使用 `& $adb -s $serial emu kill` 退出。
