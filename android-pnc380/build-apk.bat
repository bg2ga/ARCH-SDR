@echo off
setlocal EnableExtensions
cd /d "%~dp0"
set "APP_VERSION_CODE=4"
set "APP_VERSION_NAME=0.1.3"
set "JAVA_HOME=C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot"
set "SDK=%~dp0..\tools\android-sdk"
for %%I in ("%SDK%") do set "SDK=%%~fI"
set "BT=%SDK%\build-tools\35.0.0"
set "PLATFORM=%SDK%\platforms\android-35"
set "ANDROID_JAR=%PLATFORM%\android.jar"
set "KEYSTORE=%~dp0..\ARCH-SDR-Android\keystore\arch-sdr-release.jks"
set "STOREPASS=archsdr2026"

if not exist "%ANDROID_JAR%" exit /b 1
if not exist "%KEYSTORE%" exit /b 1
if exist build rmdir /s /q build
mkdir build\gen build\classes build\dex build\res-compiled
mkdir dist 2>nul
"%BT%\aapt2.exe" compile --dir app\src\main\res -o build\res.zip || exit /b 1
"%BT%\aapt2.exe" link -o build\app-base.apk -I "%ANDROID_JAR%" --manifest app\src\main\AndroidManifest.xml --java build\gen --min-sdk-version 21 --target-sdk-version 35 --version-code %APP_VERSION_CODE% --version-name %APP_VERSION_NAME% --auto-add-overlay build\res.zip || exit /b 1
"%JAVA_HOME%\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -classpath "%ANDROID_JAR%" -d build\classes build\gen\cn\mlcia\archsdr\pnc380\R.java app\src\main\java\cn\mlcia\archsdr\pnc380\Preset.java app\src\main\java\cn\mlcia\archsdr\pnc380\GatewayClient.java app\src\main\java\cn\mlcia\archsdr\pnc380\SdrPlaybackService.java app\src\main\java\cn\mlcia\archsdr\pnc380\MainActivity.java || exit /b 1
"%JAVA_HOME%\bin\jar.exe" cf build\classes.jar -C build\classes . || exit /b 1
call "%BT%\d8.bat" --lib "%ANDROID_JAR%" --min-api 21 --release --output build\dex build\classes.jar || exit /b 1
copy /y build\app-base.apk build\app-unsigned.apk >nul
"%JAVA_HOME%\bin\jar.exe" uf build\app-unsigned.apk -C build\dex classes.dex || exit /b 1
"%BT%\zipalign.exe" -f -p 4 build\app-unsigned.apk build\app-aligned.apk || exit /b 1
call "%BT%\apksigner.bat" sign --ks "%KEYSTORE%" --ks-key-alias archsdr --ks-pass pass:%STOREPASS% --key-pass pass:%STOREPASS% --out dist\ARCH-SDR-PNC380-%APP_VERSION_NAME%.apk build\app-aligned.apk || exit /b 1
call "%BT%\apksigner.bat" verify --verbose --print-certs dist\ARCH-SDR-PNC380-%APP_VERSION_NAME%.apk || exit /b 1
echo Built: dist\ARCH-SDR-PNC380-%APP_VERSION_NAME%.apk
