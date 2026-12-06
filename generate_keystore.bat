@echo off
REM 生成签名 keystore（用于 release 签名）
REM 需要 JDK 环境（Android Studio 自带 JDK，位于 jbr 目录）

setlocal

set KEYSTORE=release.keystore
set ALIAS=canteen_menu
set STORE_PASS=canteen123456
set KEY_PASS=canteen123456

REM 尝试定位 keytool（Android Studio 自带 JDK）
set KEYTOOL=keytool
where keytool >nul 2>nul
if %errorlevel% neq 0 (
    REM 常见 Android Studio JDK 路径
    if exist "%LOCALAPPDATA%\Android\Sdk\..\..\jbr\bin\keytool.exe" set KEYTOOL=%LOCALAPPDATA%\Android\Sdk\..\..\jbr\bin\keytool.exe
    if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\keytool.exe" set KEYTOOL=%ProgramFiles%\Android\Android Studio\jbr\bin\keytool.exe
    if exist "%ProgramFiles%\Android\Android Studio1\jbr\bin\keytool.exe" set KEYTOOL=%ProgramFiles%\Android\Android Studio1\jbr\bin\keytool.exe
)

echo 使用 keytool: %KEYTOOL%

"%KEYTOOL%" -genkeypair -v ^
    -keystore "%KEYSTORE%" ^
    -alias "%ALIAS%" ^
    -keyalg RSA -keysize 2048 -validity 10000 ^
    -storepass "%STORE_PASS%" -keypass "%KEY_PASS%" ^
    -dname "CN=Canteen Menu, OU=Canteen, O=Canteen, L=Meihekou, ST=Jilin, C=CN"

if %errorlevel% equ 0 (
    echo.
    echo keystore 生成成功：%KEYSTORE%
    echo 正在生成 keystore.properties ...
    (
        echo storeFile=release.keystore
        echo storePassword=%STORE_PASS%
        echo keyAlias=%ALIAS%
        echo keyPassword=%KEY_PASS%
    ) > keystore.properties
    echo keystore.properties 已生成。
) else (
    echo 生成失败，请确认已安装 JDK 或 Android Studio。
)

endlocal
pause
