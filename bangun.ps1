# Membuat laci-hp.apk tanpa Gradle dan tanpa unduhan: Android SDK dan JDK 17 saja.
# Pakai: powershell -ExecutionPolicy Bypass -File bangun.ps1
$ErrorActionPreference = 'Stop'
$version = '0.4.5'; $code = 11
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$tools = "$sdk\build-tools\36.0.0"
$android = "$sdk\platforms\android-36\android.jar"
$jdk = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\javac.exe")) { "$env:JAVA_HOME\bin" } else { 'C:\Program Files\Java\jdk-17\bin' }
$work = Join-Path $env:TEMP 'laci-hp-bangun'
$apk = Join-Path $PSScriptRoot 'laci-hp.apk'

function Invoke-Step([string]$program, [string[]]$words) {
    & $program @words
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $program -Leaf) gagal" }
}

if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Force "$work\classes", "$work\tes", "$work\dex" | Out-Null
$source = (Get-ChildItem "$PSScriptRoot\src" -Recurse -Filter *.java).FullName

# The protocol first; it needs no phone.
Invoke-Step "$jdk\javac.exe" @('-encoding', 'UTF-8', '-d', "$work\tes", "$PSScriptRoot\src\id\laci\hp\Laptop.java", "$PSScriptRoot\tes\Coba.java")
# A certificate for the laptop that the test plays.
Invoke-Step "$jdk\keytool.exe" @('-genkeypair', '-keystore', "$work\tes.p12", '-storepass', 'laci-tes', '-alias', 'tes', '-keyalg', 'EC', '-dname', 'CN=tes')
Invoke-Step "$jdk\java.exe" @('-Xmx48m', '-cp', "$work\tes", 'id.laci.hp.Coba', "$work\tes.p12")

Invoke-Step "$tools\aapt2.exe" @('compile', '--dir', "$PSScriptRoot\res", '-o', "$work\res.zip")
Invoke-Step "$tools\aapt2.exe" @('link', '-o', "$work\app.apk", '-I', $android, '--manifest', "$PSScriptRoot\AndroidManifest.xml",
    '--min-sdk-version', '26', '--target-sdk-version', '36', '--version-code', "$code", '--version-name', $version, '--java', "$work\gen", "$work\res.zip")
# Java 8 with android.jar as the only library, so nothing gets in that a phone does not have.
Invoke-Step "$jdk\javac.exe" (@('-encoding', 'UTF-8', '-source', '8', '-target', '8', '-Xlint:-options', '-nowarn',
    '-bootclasspath', "$android;$tools\core-lambda-stubs.jar", '-d', "$work\classes", "$work\gen\id\laci\hp\R.java") + $source)
$classes = (Get-ChildItem "$work\classes" -Recurse -Filter *.class).FullName
Invoke-Step "$jdk\java.exe" (@('-cp', "$tools\lib\d8.jar", 'com.android.tools.r8.D8', '--release', '--min-api', '26', '--lib', $android, '--output', "$work\dex") + $classes)
Push-Location "$work\dex"
try { Invoke-Step "$tools\aapt.exe" @('add', "$work\app.apk", 'classes.dex') } finally { Pop-Location }
Invoke-Step "$tools\zipalign.exe" @('-f', '-p', '4', "$work\app.apk", "$work\aligned.apk")
# The real key lives outside the repository. Without it the debug key signs: fine for trying, but a phone
# does not accept that as an update of a released Laci.
$key = "$env:USERPROFILE\.android\laci.p12"
$sign = if (Test-Path $key) { @('--ks', $key, '--ks-pass', "file:$env:USERPROFILE\.android\laci-sandi.txt", '--ks-key-alias', 'laci') }
    else { @('--ks', "$env:USERPROFILE\.android\debug.keystore", '--ks-pass', 'pass:android', '--ks-key-alias', 'androiddebugkey') }
Invoke-Step "$jdk\java.exe" (@('-jar', "$tools\lib\apksigner.jar", 'sign') + $sign + @('--v4-signing-enabled', 'false', '--out', $apk, "$work\aligned.apk"))
Write-Output "$apk ($([math]::Round((Get-Item $apk).Length / 1KB)) KB)"
