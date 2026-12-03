@echo off
setlocal EnableExtensions
cd /d "%~dp0"
set "APP_VERSION_CODE=3"
set "APP_VERSION_NAME=1.2.0"
set "JAVA_HOME=C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot"
set "SDK=%~dp0..\tools\android-sdk"
for %%I in ("%SDK%") do set "SDK=%%~fI"
set "BT=%SDK%\build-tools\35.0.0"
set "PLATFORM=%SDK%\platforms\android-35"
set "ANDROID_JAR=%PLATFORM%\android.jar"

if not exist "%ANDROID_JAR%" (
  echo ERROR: Android SDK 35 not found at "%SDK%"
  exit /b 1
)
if not exist "%JAVA_HOME%\bin\javac.exe" (
  echo ERROR: JDK 17 not found at "%JAVA_HOME%"
  exit /b 1
)

if exist build rmdir /s /q build
mkdir build\gen build\classes build\dex build\res-compiled
mkdir dist 2>nul
mkdir keystore 2>nul

echo [1/8] Compile resources
"%BT%\aapt2.exe" compile --dir app\src\main\res -o build\res.zip
if errorlevel 1 exit /b 1

echo [2/8] Link resources
"%BT%\aapt2.exe" link ^
  -o build\app-base.apk ^
  -I "%ANDROID_JAR%" ^
  --manifest app\src\main\AndroidManifest.xml ^
  --java build\gen ^
  --min-sdk-version 23 ^
  --target-sdk-version 35 ^
  --version-code %APP_VERSION_CODE% ^
  --version-name %APP_VERSION_NAME% ^
  --auto-add-overlay ^
  build\res.zip
if errorlevel 1 exit /b 1

echo [3/8] Compile Java
"%JAVA_HOME%\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 ^
  -classpath "%ANDROID_JAR%" ^
  -d build\classes ^
  build\gen\cn\mlcia\archsdr\R.java ^
  app\src\main\java\cn\mlcia\archsdr\MainActivity.java ^
  app\src\main\java\cn\mlcia\archsdr\Updater.java ^
  app\src\main\java\cn\mlcia\archsdr\ApkProvider.java
if errorlevel 1 exit /b 1

echo [4/8] Dex
"%JAVA_HOME%\bin\jar.exe" cf build\classes.jar -C build\classes .
if errorlevel 1 exit /b 1
call "%BT%\d8.bat" --lib "%ANDROID_JAR%" --min-api 23 --release --output build\dex build\classes.jar
if errorlevel 1 exit /b 1

echo [5/8] Package APK
copy /y build\app-base.apk build\app-unsigned.apk >nul
"%JAVA_HOME%\bin\jar.exe" uf build\app-unsigned.apk -C build\dex classes.dex
if errorlevel 1 exit /b 1

echo [6/8] Align
"%BT%\zipalign.exe" -f -p 4 build\app-unsigned.apk build\app-aligned.apk
if errorlevel 1 exit /b 1

echo [7/8] Sign
if not exist keystore\arch-sdr-release.jks (
  "%JAVA_HOME%\bin\keytool.exe" -genkeypair -v ^
    -keystore keystore\arch-sdr-release.jks ^
    -storetype JKS -storepass archsdr2026 -keypass archsdr2026 ^
    -alias archsdr -keyalg RSA -keysize 3072 -validity 10000 ^
    -dname "CN=ARCH-SDR, O=ARCH, L=Harbin, ST=Heilongjiang, C=CN"
  if errorlevel 1 exit /b 1
)
call "%BT%\apksigner.bat" sign ^
  --ks keystore\arch-sdr-release.jks ^
  --ks-key-alias archsdr ^
  --ks-pass pass:archsdr2026 ^
  --key-pass pass:archsdr2026 ^
  --out dist\ARCH-SDR-%APP_VERSION_NAME%.apk ^
  build\app-aligned.apk
if errorlevel 1 exit /b 1

echo [8/8] Verify
call "%BT%\apksigner.bat" verify --verbose --print-certs dist\ARCH-SDR-%APP_VERSION_NAME%.apk
if errorlevel 1 exit /b 1

if exist dist\README_中文.md copy /y README_中文.md dist\README_中文.md >nul
if exist dist\ARCH-SDR-icon.png copy /y dist\ARCH-SDR-icon.png dist\ARCH-SDR-icon.png >nul
echo.
echo Built: dist\ARCH-SDR-%APP_VERSION_NAME%.apk
