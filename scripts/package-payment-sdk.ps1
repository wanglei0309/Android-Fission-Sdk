# Packages Payment Watch SDK artifacts per layered architecture (Infineon overview).
# Run from repo root: .\scripts\package-payment-sdk.ps1

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $root

$ver = "2.4.7"
$out = Join-Path $root "exports\payment-sdk-$ver"
$layered = Join-Path $out "layered"
$fission = Join-Path $out "fission"

New-Item -ItemType Directory -Force -Path $layered, $fission | Out-Null

$env:GRADLE_USER_HOME = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { "$env:USERPROFILE\.gradle" }

Write-Host "Building layered SDK modules..."
& .\gradlew.bat `
  :iwearable:jar `
  :secora_wearable:assembleRelease `
  :secora_ble:assembleRelease `
  :fissionsdk_v2:assembleRelease `
  :bundle_core:assembleRelease `
  --no-daemon -q
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }

function Copy-IfExists($src, $dstDir, $dstName) {
  if (Test-Path -LiteralPath $src) {
    Copy-Item -LiteralPath $src -Destination (Join-Path $dstDir $dstName) -Force
    Write-Host "  + $dstName"
  } else {
    Write-Warning "Missing: $src"
  }
}

Write-Host "Copying to $out ..."
Copy-IfExists (Join-Path $root "iwearable\build\libs\iwearable-$ver.jar") $layered "iwearable-$ver.jar"
Copy-IfExists (Join-Path $root "secora_wearable\build\outputs\aar\secora-wearable-sdk$ver.aar") $layered "secora-wearable-sdk$ver.aar"
Copy-IfExists (Join-Path $root "secora_ble\build\outputs\aar\secora-ble-sdk$ver.aar") $layered "secora-ble-sdk$ver.aar"
Copy-IfExists (Join-Path $root "pay_wallet\libs\secora-wallet-sdk$ver.aar") $layered "secora-wallet-sdk$ver.aar"
Copy-IfExists (Join-Path $root "pay_wallet\libs\secora-nfc-sdk$ver.aar") $layered "secora-nfc-sdk$ver.aar"

Copy-IfExists (Join-Path $root "fissionsdk_v2\build\outputs\aar\fissionsdk_v2-release-v$ver.aar") $fission "fissionsdk_v2-release-v$ver.aar"
Copy-IfExists (Join-Path $root "bundle_core\build\outputs\aar\fissionsdk_v2-release-v$ver.aar") $fission "fissionsdk_v2-release-v$ver-monolithic.aar"

$manifest = @"
Payment Watch SDK bundle ($ver)
================================

layered/  — Infineon-aligned stack (compose dependencies yourself)
fission/  — Linwear Fission SDK + payment façade
  * fissionsdk_v2-release-v$ver.aar          — payment APIs only (requires layered Wearable + iWearable)
  * fissionsdk_v2-release-v$ver-monolithic.aar — Titan bundle (embeds fissionsdk_v2 + iwearable + secora_wearable + legacy modules)

Docs: docs/PAYMENT_SDK_LAYERED_INTEGRATION_ZH.md
      docs/PAYMENT_SDK_LAYERED_INTEGRATION_EN.md
"@
Set-Content -Path (Join-Path $out "README.txt") -Value $manifest -Encoding UTF8

Write-Host "Done: $out"