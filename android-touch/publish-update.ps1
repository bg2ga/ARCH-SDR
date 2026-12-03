param(
    [Parameter(Mandatory = $true)][int]$VersionCode,
    [Parameter(Mandatory = $true)][string]$VersionName,
    [string]$Notes = "ARCH-SDR 功能更新",
    [string]$Password = $env:ARCH_95_PASSWORD
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

if ([string]::IsNullOrWhiteSpace($Password)) {
    $Secure = Read-Host "请输入 by2aa@192.168.28.95 的 SSH 密码" -AsSecureString
    $Bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try {
        $Password = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($Bstr)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($Bstr)
    }
}

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Dist = Join-Path $Root "dist"
$Apk = Join-Path $Dist "ARCH-SDR-$VersionName.apk"
$Stage = Join-Path $Root "release\arch-sdr-$VersionName"
$StageApk = Join-Path $Stage "ARCH-SDR-$VersionName.apk"
$SourceArchive = Join-Path $Stage "ARCH-SDR-source-$VersionName.tar.gz"
$NotesPath = Join-Path $Stage "notes.md"
$Remote = "by2aa@192.168.28.95"
$HostKey = "SHA256:pW0Jarq/1y+R3mtN6I30FkJoJLgvwRNNQw0yyLNSN6M"
$Pscp = "pscp"
$Plink = "plink"
$Incoming = "/srv/arch-releases/incoming/arch-sdr-$VersionName"
$Published = "/srv/arch-releases/apps/arch-sdr/$VersionName"
$OtaUrl = "https://hljrsa.cn:50113/releases/ota/arch-sdr-version.json"

if (-not (Test-Path -LiteralPath $Apk)) {
    throw "找不到 APK：$Apk。请先修改 build-apk.bat 的版本号并运行 build-apk.bat。"
}

$aapt2 = Join-Path $Root "..\tools\android-sdk\build-tools\35.0.0\aapt2.exe"
$Badging = & $aapt2 dump badging $Apk
$Expected = "versionCode='$VersionCode' versionName='$VersionName'"
if (-not ($Badging -match [regex]::Escape($Expected))) {
    throw "APK 版本与参数不一致。需要：$Expected"
}
if (-not ($Badging -match "package: name='cn\.mlcia\.archsdr'")) {
    throw "APK 包名不是 cn.mlcia.archsdr"
}

New-Item -ItemType Directory -Path $Stage -Force | Out-Null
Copy-Item -LiteralPath $Apk -Destination $StageApk -Force
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$NotesText = "# ARCH-SDR $VersionName" + [Environment]::NewLine + [Environment]::NewLine + $Notes + [Environment]::NewLine
[System.IO.File]::WriteAllText($NotesPath, $NotesText, $Utf8NoBom)
& tar.exe -czf $SourceArchive -C $Root app/src/main generate_icons.py README_中文.md
if ($LASTEXITCODE -ne 0) { throw "源码压缩包生成失败" }

& $Plink -batch -ssh -pw $Password -hostkey $HostKey $Remote "test -d '$Published'"
if ($LASTEXITCODE -eq 0) { throw "95 上已经存在 arch-sdr $VersionName，禁止覆盖历史版本" }
& $Plink -batch -ssh -pw $Password -hostkey $HostKey $Remote "mkdir -p '$Incoming'"
if ($LASTEXITCODE -ne 0) { throw "无法创建 95 incoming 目录" }

& $Pscp -batch -pw $Password -hostkey $HostKey $StageApk $SourceArchive $NotesPath "$($Remote):$Incoming/"
if ($LASTEXITCODE -ne 0) { throw "发布文件上传失败" }

$RemoteScript = @"
#!/bin/bash
set -euo pipefail
arch-release-publish \
  --slug arch-sdr \
  --name "ARCH-SDR" \
  --version "$VersionName" \
  --version-code $VersionCode \
  --category "SDR接收" \
  --description "树莓派 OpenWebRX+ 安卓客户端" \
  --source "$Incoming"
"@
$RemoteScriptPath = Join-Path $env:TEMP "publish-arch-sdr-$VersionName.sh"
[System.IO.File]::WriteAllText($RemoteScriptPath, $RemoteScript, $Utf8NoBom)
& $Pscp -batch -pw $Password -hostkey $HostKey $RemoteScriptPath "$($Remote):/tmp/publish-arch-sdr.sh"
if ($LASTEXITCODE -ne 0) { throw "95 发布脚本上传失败" }
& $Plink -batch -ssh -pw $Password -hostkey $HostKey $Remote "bash /tmp/publish-arch-sdr.sh"
if ($LASTEXITCODE -ne 0) { throw "95 发布失败" }

$Manifest = Invoke-RestMethod -Uri $OtaUrl -UseBasicParsing
if ([int]$Manifest.versionCode -ne $VersionCode -or [string]$Manifest.versionName -ne $VersionName) {
    throw "95 OTA 清单版本不正确"
}
$TempApk = Join-Path $env:TEMP "arch-sdr-$VersionName-public.apk"
Invoke-WebRequest -Uri $Manifest.apkUrl -OutFile $TempApk -UseBasicParsing
$Hash = (Get-FileHash -LiteralPath $TempApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($Hash -ne ([string]$Manifest.sha256).ToLowerInvariant()) {
    throw "95 公网 APK 的 SHA-256 与 OTA 清单不一致"
}
if ((Get-Item -LiteralPath $TempApk).Length -ne [long]$Manifest.size) {
    throw "95 公网 APK 大小与 OTA 清单不一致"
}

Copy-Item -LiteralPath $Apk -Destination (Join-Path $Dist "ARCH-SDR_安卓版.apk") -Force
$LocalManifest = Join-Path $Dist "arch-sdr-version.json"
[System.IO.File]::WriteAllText($LocalManifest, ($Manifest | ConvertTo-Json -Depth 8) + [Environment]::NewLine, $Utf8NoBom)
Remove-Item -LiteralPath $TempApk -Force -ErrorAction SilentlyContinue
Remove-Item -LiteralPath $RemoteScriptPath -Force -ErrorAction SilentlyContinue

Write-Host "发布完成：arch-sdr $VersionName / versionCode $VersionCode"
Write-Host "OTA：$OtaUrl"
Write-Host "APK：$($Manifest.apkUrl)"
Write-Host "SHA256：$($Manifest.sha256)"
