@echo off
REM ============================================================
REM  一键构建 release APK（Windows）
REM  前置：已安装 JDK 17 + Android SDK（或 Android Studio）
REM  若使用 Android Studio 自带 JDK，脚本会自动探测。
REM ============================================================
setlocal EnableDelayedExpansion

echo === 检测 JDK ===
set JAVA_HOME_SAVED=%JAVA_HOME%

REM 优先使用 Android Studio 自带 JDK（jbr）
if exist "%ProgramFiles%\Android\Android Studio\jbr" (
    set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
    echo 使用 Android Studio 自带 JDK: !JAVA_HOME!
) else if exist "%ProgramFiles%\Android\Android Studio1\jbr" (
    set "JAVA_HOME=%ProgramFiles%\Android\Android Studio1\jbr"
    echo 使用 Android Studio 自带 JDK: !JAVA_HOME!
)

if not defined JAVA_HOME (
    echo [警告] 未检测到 JDK，请设置 JAVA_HOME 环境变量指向 JDK 17。
)

echo.
echo === 检测 Android SDK ===
if not defined ANDROID_HOME (
    set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
)
if not exist "%ANDROID_HOME%" (
    echo [错误] 未找到 Android SDK，请安装 Android Studio 或设置 ANDROID_HOME。
    echo 常见路径：%LOCALAPPDATA%\Android\Sdk
    exit /b 1
)
echo Android SDK: %ANDROID_HOME%

echo.
echo === 生成签名 keystore（若不存在）===
if not exist release.keystore (
    echo keystore 不存在，开始生成...
    call generate_keystore.bat
) else (
    echo keystore 已存在，跳过。
)

echo.
echo === 开始构建 release APK ===
call gradlew.bat assembleRelease

if %errorlevel% neq 0 (
    echo.
    echo [错误] 构建失败，请检查上方日志。
    exit /b 1
)

echo.
echo === 构建成功 ===
echo APK 位置：app\build\outputs\apk\release\app-release.apk
echo.

endlocal
