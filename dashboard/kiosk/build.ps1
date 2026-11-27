$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$gradle = (Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists\gradle-8.14.3-bin" -Recurse -Filter "gradle.bat" | Select-Object -First 1).FullName
if (-not $gradle) { throw "gradle 8.14.3 not found in ~/.gradle/wrapper/dists" }

if (Test-Path build\assets) { Remove-Item build\assets -Recurse -Force }
if ($env:KIOSK_SITE) {
  if (-not (Test-Path (Join-Path $env:KIOSK_SITE 'index.html'))) { throw "KIOSK_SITE has no index.html: $env:KIOSK_SITE" }
  New-Item -ItemType Directory build\assets\site -Force | Out-Null
  Copy-Item -Recurse -Path (Join-Path $env:KIOSK_SITE '*') -Destination build\assets\site
  Write-Output "Bundling $env:KIOSK_SITE as http://127.0.0.1:8765/"
}

& $gradle assembleDebug --no-daemon
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed ($LASTEXITCODE)" }

Copy-Item 'build\outputs\apk\debug\homehq-debug.apk' 'build\homehq.apk' -Force
Write-Output "Built kiosk\build\homehq.apk"
