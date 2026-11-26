$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$bt  = if (Test-Path "$sdk\build-tools\34.0.0") { "$sdk\build-tools\34.0.0" } else { (Get-ChildItem "$sdk\build-tools" | Sort-Object Name -Descending | Select-Object -First 1).FullName }
$jar = if (Test-Path "$sdk\platforms\android-34\android.jar") { "$sdk\platforms\android-34\android.jar" } else { (Get-ChildItem "$sdk\platforms\android-*\android.jar" | Sort-Object FullName -Descending | Select-Object -First 1).FullName }
$ks  = "$env:USERPROFILE\.android\debug.keystore"
$outDir = Resolve-Path "$PSScriptRoot\..\..\diagnostics" -ErrorAction SilentlyContinue
if (-not $outDir) {
  New-Item -ItemType Directory -Force "$PSScriptRoot\..\..\diagnostics" | Out-Null
}
$out = "$PSScriptRoot\..\..\diagnostics\kodak-recovery.apk"

if (Test-Path "$PSScriptRoot\build") { Remove-Item "$PSScriptRoot\build" -Recurse -Force }
New-Item -ItemType Directory "$PSScriptRoot\build\classes" | Out-Null

function Run($exe, [string[]]$a) {
  & $exe @a
  if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" }
}

Run "$bt\aapt2.exe" @('link', '-o', "$PSScriptRoot\build\base.apk", '-I', $jar, '--manifest', "$PSScriptRoot\AndroidManifest.xml",
  '--version-code', '5', '--version-name', '2.0')

$src = (Get-ChildItem "$PSScriptRoot\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Run 'javac' (@('-nowarn', '-source', '8', '-target', '8', '-classpath', $jar, '-d', "$PSScriptRoot\build\classes") + $src)

$classes = (Get-ChildItem "$PSScriptRoot\build\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName })
Run "$bt\d8.bat" (@('--min-api', '23', '--lib', $jar, '--output', "$PSScriptRoot\build") + $classes)

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open((Resolve-Path "$PSScriptRoot\build\base.apk"), 'Update')
[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Resolve-Path "$PSScriptRoot\build\classes.dex"), 'classes.dex') | Out-Null
$zip.Dispose()

Run "$bt\zipalign.exe" @('-f', '4', "$PSScriptRoot\build\base.apk", "$PSScriptRoot\build\aligned.apk")

if (-not (Test-Path $ks)) {
  New-Item -ItemType Directory -Force (Split-Path $ks) | Out-Null
  Run 'keytool' @('-genkeypair', '-keystore', $ks, '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey',
    '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Android Debug,O=Android,C=US')
}

Run "$bt\apksigner.bat" @('sign', '--ks', $ks, '--ks-pass', 'pass:android', '--key-pass', 'pass:android',
  '--v4-signing-enabled', 'false', '--out', $out, "$PSScriptRoot\build\aligned.apk")

Run "$bt\apksigner.bat" @('verify', $out)
Write-Output "Built and verified: $out"
