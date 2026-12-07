# 食堂菜单 · 员工查看端 Android 应用

面向员工的 Android 客户端：**每个工作日按用户设定的时间自动推送当天食堂菜单通知**（默认 11:00，可自由更改），点击通知直达当天菜单页面。支持节假日例外配置、设备重启后恢复调度、省电策略引导、华为/鸿蒙系统兼容、应用内一键更新。

---

## 一、功能清单

| 功能 | 说明 |
|------|------|
| 每日菜单通知 | 工作日按用户设定时间自动推送当天菜单（菜名 + 汤 + 主食） |
| 自定义通知时间 | 应用内自由设置通知时/分，修改后即时生效 |
| 通知点击直达 | 点击通知打开应用并直接显示本周菜单（高亮今天） |
| 节假日例外 | 支持配置不推送的日期（节假日），以及调休补班需推送的日期 |
| 通知权限申请 | Android 13+ 运行时申请 `POST_NOTIFICATIONS`，并主动检测权限重置 |
| 通知渠道自检 | 检测通知渠道是否被系统禁用/降级，引导重新开启 |
| 后台定时任务 | 基于 WorkManager，规避后台任务限制 |
| 设备重启恢复 | WorkManager 持久化 + BootReceiver 兜底 |
| 省电策略提示 | 检测并引导关闭电量优化、自启动白名单（含华为/鸿蒙专属引导） |
| 应用内更新 | 点击「检查更新」自动检测、下载、安装新版本 APK |
| 菜单更新 | 支持通过覆盖 JSON 更新菜单数据 |

---

## 二、项目结构

```
StaffMenuApp/
├── build.gradle.kts                 # 根构建脚本
├── settings.gradle.kts
├── gradle.properties
├── gradle/wrapper/
│   └── gradle-wrapper.properties    # Gradle 8.2
├── generate_keystore.bat / .sh      # 签名 keystore 生成脚本
├── build_release.bat                # 一键构建脚本（Windows）
└── app/
    ├── build.gradle.kts             # 模块构建脚本（含签名配置）
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── assets/
        │   ├── menu.json            # 内置菜单数据
        │   └── holidays.json        # 内置节假日配置
        ├── java/com/canteen/menu/
        │   ├── MenuApplication.kt   # 通知渠道初始化（自检）+ 首次调度
        │   ├── MainActivity.kt      # 主界面（本周菜单 + 通知健康自检 + 更新入口）
        │   ├── MenuActivity.kt      # 菜单详情页（本周整周展示 + 高亮今天）
        │   ├── SettingsActivity.kt  # 设置页（开关/自定义时间/节假日）
        │   ├── MenuModels.kt        # 数据模型
        │   ├── MenuRepository.kt    # 数据仓库（菜单/节假日/工作日判断）
        │   ├── MenuScheduler.kt     # WorkManager 定时调度（按用户时间对齐）
        │   ├── MenuNotifyWorker.kt  # 通知 Worker（时间窗口判断）
        │   ├── MenuNotifier.kt      # 通知构造与发送
        │   ├── BootReceiver.kt      # 重启恢复调度
        │   ├── BatteryHelper.kt     # 省电策略检测 + 华为/鸿蒙自启动引导
        │   ├── WeekMenuRenderer.kt  # 本周菜单整周渲染（高亮今天）
        │   └── AppUpdater.kt        # 应用内更新（检测/下载/安装）
        └── res/                     # 布局、主题、图标、FileProvider 路径等资源
```

---

## 三、构建 APK

> **💡 推荐：云端构建（无需本地装任何环境）**
> 如果你不想在自己电脑上安装 JDK / Android SDK / Android Studio，
> 可以用 GitHub Actions 免费云端构建，从零到拿到 APK 的完整步骤见
> **[《云端构建教程.md》](./云端构建教程.md)**。

### 前提环境（本地构建才需要）

- **JDK 17**（Android Studio 自带 jbr 亦可）
- **Android SDK**（Android Studio 安装时自动配置，或独立安装）
- 首次构建会自动下载 Gradle 8.2 及依赖（需联网）

### 方式一：Android Studio（推荐，最省事）

1. 用 Android Studio 打开本 `StaffMenuApp` 目录（会自动识别为 Gradle 项目并下载 wrapper 与依赖）。
2. 等待 Gradle Sync 完成。
3. 菜单栏 `Build` → `Build Bundle(s) / APK(s)` → `Build APK(s)`。
4. 构建产物在 `app/build/outputs/apk/debug/app-debug.apk`。

> 生成正式签名版：先运行 `generate_keystore.bat` 生成 `release.keystore` + `keystore.properties`，再 `Build` → `Generate Signed Bundle / APK`。

### 方式二：命令行（Windows）

```bat
:: 1. 生成签名 keystore（仅首次）
generate_keystore.bat

:: 2. 一键构建 release APK（自动探测 JDK 与 SDK）
build_release.bat
```

或手动执行：

```bat
:: 设置环境变量（按实际路径修改）
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk

:: 构建 release APK
gradlew.bat assembleRelease
```

构建产物：`app/build/outputs/apk/release/app-release.apk`

### 方式三：命令行（Linux / macOS）

```bash
./generate_keystore.sh
./gradlew assembleRelease
```

---

## 四、菜单数据配置

### 1. 内置菜单 `assets/menu.json`

```json
{
  "version": "2026-12-07",
  "weeks": [
    {
      "monday": "2026-12-07",
      "days": [
        {
          "date": "2026-12-07",
          "dishes": ["红烧肉炖干豆腐扣", "尖椒炒土豆片", "手撕猪心"],
          "soup": "紫菜蛋花汤",
          "staple": "米饭"
        }
      ]
    }
  ]
}
```

- `date`：日期，`YYYY-MM-DD` 格式。
- `dishes`：当天菜名数组。
- `soup`：汤（可为空字符串）。
- `staple`：主食（可为空字符串）。

**更新菜单**：修改此 JSON 后重新打包 APK 即可。也可在应用内通过「运行时覆盖」机制更新（见下方「运行时更新」）。

### 2. 节假日配置 `assets/holidays.json`

```json
{
  "holidays": ["2026-05-01", "2026-10-01"],
  "makeupWorkdays": ["2026-10-10"]
}
```

- `holidays`：这些日期即使落在周一至周五也**不推送**。
- `makeupWorkdays`：调休补班的周末，这些日期虽然落在周六/周日但**需要推送**。

节假日也可在应用内「设置」页动态编辑（见「六、使用说明」）。

---

## 五、关键技术实现说明

### 1. 通知权限（Android 13+）

- `AndroidManifest.xml` 声明 `POST_NOTIFICATIONS`。
- `MainActivity` 首次启动时通过 `ActivityResultContracts.RequestPermission` 申请。
- 未授权时通知不会显示，应用会 Toast 提示。

### 2. 自定义通知时间

- 通知时间**完全由用户配置**，不再写死 11:00。默认值仍为 11:00，用户可在「设置」页任意修改时/分。
- `MenuScheduler.rescheduleDailyNotification` 在用户修改时间后，用 `ExistingPeriodicWorkPolicy.REPLACE` 重新对齐 `initialDelay` 到新时间点，确保按新时间准确触发。
- 后台任务仍是「每 15 分钟唤醒 + 时间窗口命中 + 当天去重」，兼顾系统后台限制与准确触发。

### 3. 后台定时任务限制

- 使用 **WorkManager** 的 `PeriodicWorkRequest`（周期 15 分钟，满足系统最小间隔限制）。
- 策略：每 15 分钟唤醒一次 `MenuNotifyWorker`，Worker 内部判断「是否工作日 + 是否到达用户设定时间（±30 分钟窗口）」，命中才真正发通知。
- 这样即使系统对后台任务做了节流延迟，也能在目标时间后 15 分钟内补发。

### 4. 设备重启后恢复调度

- WorkManager 将任务持久化到系统数据库，**设备重启后自动恢复**，无需额外处理。
- 额外注册 `BootReceiver`（监听 `BOOT_COMPLETED` + `QUICKBOOT_POWERON`）在重启后 `scheduleDailyNotification` 兜底一次。

### 5. 省电策略提示（含华为/鸿蒙）

- `BatteryHelper` 检测 `PowerManager.isIgnoringBatteryOptimizations`。
- 提供「关闭电量优化」「打开应用设置」入口，引导用户将应用加入白名单、允许自启动。
- 华为/鸿蒙设备专属：检测 `Build.MANUFACTURER/BRAND`，引导用户到「应用启动管理」开启「允许自启动」「允许后台活动」「允许关联启动」。

### 6. 华为/鸿蒙系统升级后通知失效排查

华为/鸿蒙系统大版本升级后，通知失效的常见原因及本应用的应对：

| 原因 | 本应用的处理 |
|------|------|
| 通知权限被系统重置为关闭 | `MainActivity.onResume` 主动检测 `POST_NOTIFICATIONS`，未授权立即弹申请 |
| 通知渠道被系统禁用/降级 | 启动时重新创建渠道（震动/声音/角标/锁屏可见），并检测 `IMPORTANCE_NONE` 引导去通知设置开启 |
| 后台进程被系统杀死 | WorkManager 持久化 + BootReceiver；省电白名单引导 |
| 自启动被关闭 | 华为专属引导到「应用启动管理」 |
| 版本号未变导致无升级感知 | 应用内更新（见下方第 7 节） |

### 7. 应用内更新

- 点击主界面「检查更新」→ 从更新服务器读取 `version.json`（含 `versionCode`/`versionName`/`apkUrl`/`changelog`）→ 比对本地 `versionCode`。
- 有新版本则提示，用户确认后通过系统 `DownloadManager` 后台下载 APK → 下载完成自动跳转系统安装器安装。
- 所需权限：
  - `INTERNET` / `ACCESS_NETWORK_STATE`（下载）
  - `REQUEST_INSTALL_PACKAGES`（Android 8.0+ 安装未知来源应用，需用户手动授权一次）
  - `FileProvider`（`res/xml/file_paths.xml`）暴露下载的 APK 给系统安装器
- 更新服务器地址在 `AppUpdater.UPDATE_URL` 常量中配置（见下方「应用内更新配置」）。

### 8. 运行时菜单更新

`MenuRepository` 支持通过 `SharedPreferences` 覆盖内置菜单：

```kotlin
val repo = MenuRepository(context)
// 覆盖菜单（JSON 全文）
repo.saveMenuOverride(newMenuJson)
// 回退到内置菜单
repo.clearMenuOverride()
```

---

## 六、使用说明（面向员工/管理员）

1. **安装**：将 APK 安装到员工手机（允许「未知来源」或通过应用商店分发）。
2. **首次打开**：授权通知权限。
3. **默认行为**：每个工作日 11:00 自动弹出当天菜单通知，点击即可查看详情。
4. **配置节假日**：进入「设置」，在「节假日例外日期」中填写不推送的日期（一行一个），保存。
5. **调整通知时间**：设置页修改「通知时间」，保存后即时生效。
6. **省电设置**：若收不到通知，点主界面「省电策略设置引导」，按提示关闭电量优化、允许自启动。

---

## 七、常见问题

**Q：通知没有按时弹出？**
- 检查是否授权通知权限（Android 13+）。
- 检查是否被省电策略限制（按「省电策略设置引导」操作）。
- 确认当天是否为「工作日」且不在节假日例外列表中。

**Q：APK 安装失败？**
- 确认 Android 系统版本 ≥ 7.0（minSdk 24）。
- 确认已允许「安装未知来源应用」。

**Q：如何替换签名？**
- 重新运行 `generate_keystore.bat` 生成新 keystore，或手动修改 `keystore.properties`。
- 注意：更换签名后，已安装用户需先卸载旧版本再安装。

---

## 八、应用内更新配置

应用内更新依赖一个更新服务器，返回 `version.json`。你需要：

1. 准备一个可公开访问的服务器/静态空间，放置：
   - `version.json`：版本信息
   - `app-release.apk`：新版本 APK

2. `version.json` 格式：

```json
{
  "versionCode": 2,
  "versionName": "1.1.0",
  "apkUrl": "https://你的域名/path/app-release.apk",
  "changelog": "1. 修复华为鸿蒙通知问题\n2. 支持自定义通知时间\n3. 新增应用内更新"
}
```

- `versionCode`：**必须大于当前 APK 的 versionCode**（见 `app/build.gradle.kts` 的 `versionCode`），且每次发版递增。
- `apkUrl`：新 APK 的完整下载地址（需 https）。

3. 修改 `AppUpdater.kt` 中的 `UPDATE_URL` 常量，指向你的 `version.json` 地址。

4. 每次发版流程：
   1. 改代码 → 改 `build.gradle.kts` 的 `versionCode`/`versionName`（递增）
   2. 构建新 APK → 上传到服务器
   3. 更新服务器上的 `version.json`（versionCode 改为新值）
   4. 用户点「检查更新」即自动检测到并完成更新

> 说明：当前项目是 debug 签名。应用内更新安装时，**新旧 APK 签名必须一致**才能覆盖安装。若后续换成正式签名 keystore，请确保每次发版用同一 keystore 签名，否则会安装失败（需先卸载旧版）。

---

## 九、当前环境构建限制说明

本项目的交付环境（无 JDK、无 Android SDK、磁盘空间不足）无法直接产出 APK。上述源码、资源、签名配置与构建脚本均已就绪，在具备以下任一环境的机器上即可一键构建出可安装 APK：

- **Android Studio**（推荐），或
- **JDK 17 + Android SDK（含 cmdline-tools + platform 34 + build-tools）**

构建命令见「三、构建 APK」。
