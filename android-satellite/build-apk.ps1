$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root
$sdk = Join-Path $root '..\tools\android-sdk'
$bt = Join-Path $sdk 'build-tools\35.0.0'
$platform = Join-Path $sdk 'platforms\android-35'
$androidJar = Join-Path $platform 'android.jar'
$jdk = 'C:\Program Files\Microsoft\jdk-17.0.20.101-hotspot'
$keystore = Join-Path $root '..\ARCH-SDR-Android\keystore\arch-sdr-release.jks'
$versionCode = if ($env:APP_VERSION_CODE) { $env:APP_VERSION_CODE } else { '7' }
$versionName = if ($env:APP_VERSION_NAME) { $env:APP_VERSION_NAME } else { '0.2.4' }
$build = Join-Path $root 'build'
$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force $build, (Join-Path $build 'gen'), (Join-Path $build 'classes'), (Join-Path $build 'dex'), $dist | Out-Null
$resZip = Join-Path $build 'res.zip'
& (Join-Path $bt 'aapt2.exe') compile --dir (Join-Path $root 'app\src\main\res') -o $resZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
$baseApk = Join-Path $build 'app-base.apk'
& (Join-Path $bt 'aapt2.exe') link -o $baseApk -I $androidJar --manifest (Join-Path $root 'app\src\main\AndroidManifest.xml') --java (Join-Path $build 'gen') --min-sdk-version 26 --target-sdk-version 35 --version-code $versionCode --version-name $versionName --auto-add-overlay -A (Join-Path $root 'app\src\main\assets') $resZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }
$javaFiles = Get-ChildItem -Path (Join-Path $root 'app\src\main\java') -Recurse -Filter *.java | ForEach-Object FullName
$rJava = Join-Path $build 'gen\cn\mlcia\archsdr\satellite\R.java'
$classes = Join-Path $build 'classes'
& (Join-Path $jdk 'bin\javac.exe') -encoding UTF-8 -source 8 -target 8 -classpath $androidJar -d $classes $rJava $javaFiles
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
$classesJar = Join-Path $build 'classes.jar'
& (Join-Path $jdk 'bin\jar.exe') cf $classesJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
& (Join-Path $bt 'd8.bat') --lib $androidJar --min-api 26 --release --output (Join-Path $build 'dex') $classesJar
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }
$unsigned = Join-Path $build 'app-unsigned.apk'
Copy-Item -Force $baseApk $unsigned
& (Join-Path $jdk 'bin\jar.exe') uf $unsigned -C (Join-Path $build 'dex') classes.dex
$libStage = Join-Path $build 'lib-stage\lib'
New-Item -ItemType Directory -Force (Join-Path $libStage 'arm64-v8a'), (Join-Path $libStage 'armeabi-v7a') | Out-Null
Copy-Item -Force (Join-Path $root 'app\src\main\jniLibs\arm64-v8a\*.so') (Join-Path $libStage 'arm64-v8a')
Copy-Item -Force (Join-Path $root 'app\src\main\jniLibs\armeabi-v7a\*.so') (Join-Path $libStage 'armeabi-v7a')
& (Join-Path $jdk 'bin\jar.exe') uf $unsigned -C (Join-Path $build 'lib-stage') lib
$aligned = Join-Path $build 'app-aligned.apk'
& (Join-Path $bt 'zipalign.exe') -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }
$out = Join-Path $dist ("ARCH-SDR-Satellite-{0}.apk" -f $versionName)
& (Join-Path $bt 'apksigner.bat') sign --ks $keystore --ks-key-alias archsdr --ks-pass pass:archsdr2026 --key-pass pass:archsdr2026 --out $out $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
& (Join-Path $bt 'apksigner.bat') verify --verbose --print-certs $out
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }
Write-Host "Built: $out"


