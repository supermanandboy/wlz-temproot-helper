#requires -Version 5.1
<#
  WLZ TempRoot Helper - reproducible local build (Windows PowerShell)
  No Android SDK / Gradle required: only JDK 17 + Android build-tools + platform android.jar.

  Toolchain layout (default: .\toolchain):
    toolchain\jdk\jdk-17.0.21.1+2
    toolchain\buildtools\android-15          (aapt2.exe, aapt.exe, aidl.exe, d8.bat, zipalign.exe, apksigner.bat)
    toolchain\platform\android-35\android.jar

  Override with:  $env:WLZ_TOOLCHAIN = 'D:\android\toolchain'
  Signing:        $env:WLZ_KEYSTORE = 'C:\path\to\release.jks'
                  $env:WLZ_KEYSTORE_PASS = '...'
                  $env:WLZ_KEY_ALIAS = 'wlz'
  If WLZ_KEYSTORE is unset, a local debug keystore is generated under .\build\ (gitignored).
#>
$ErrorActionPreference = 'Stop'
$base = $PSScriptRoot
$tc   = if ($env:WLZ_TOOLCHAIN) { $env:WLZ_TOOLCHAIN } else { "$base\toolchain" }
$jdk  = if ($env:WLZ_JDK) { $env:WLZ_JDK } else { "$tc\jdk\jdk-17.0.21.1+2" }
$bt   = if ($env:WLZ_BUILDTOOLS) { $env:WLZ_BUILDTOOLS } else { "$tc\buildtools\android-15" }
$ajar = if ($env:WLZ_ANDROID_JAR) { $env:WLZ_ANDROID_JAR } else { "$tc\platform\android-35\android.jar" }
$app  = "$base\app"
$out  = "$base\build"

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$bt;$env:PATH"

foreach ($f in @("$jdk\bin\javac.exe", "$bt\aapt2.exe", "$bt\aidl.exe", "$bt\d8.bat", "$bt\zipalign.exe", "$bt\apksigner.bat", $ajar)) {
    if (-not (Test-Path $f)) { throw "Missing toolchain file: $f" }
}

New-Item -ItemType Directory -Path "$out\gen", "$out\classes", "$out\dex" -Force | Out-Null
Remove-Item "$out\res.zip", "$out\base.apk", "$out\aligned.apk", "$out\classes.jar", "$out\dex\classes.dex" -Force -ErrorAction SilentlyContinue

Write-Host '[1/9] aapt2 compile'
& "$bt\aapt2.exe" compile --dir "$app\src\main\res" -o "$out\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '[2/9] aapt2 link'
& "$bt\aapt2.exe" link -I $ajar -o "$out\base.apk" `
    --manifest "$app\src\main\AndroidManifest.xml" `
    "$out\res.zip" --java "$out\gen" `
    --min-sdk-version 26 --target-sdk-version 33 `
    --version-code 3 --version-name 1.1.1
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '[3/9] aidl'
$aidls = Get-ChildItem "$app\src\main\aidl" -Recurse -Filter '*.aidl' | ForEach-Object { $_.FullName }
& "$bt\aidl.exe" --lang=java -I "$app\src\main\aidl" -I "$app\framework-aidl" -o "$out\gen" @aidls
if ($LASTEXITCODE -ne 0) { throw 'aidl failed' }

Write-Host '[4/9] javac'
$srcs = @(Get-ChildItem "$out\gen" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
$srcs += @(Get-ChildItem "$app\src\main\java" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
& "$jdk\bin\javac.exe" -source 8 -target 8 -encoding UTF-8 `
    -cp $ajar -d "$out\classes" @srcs
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '[5/9] package classes.jar'
& "$jdk\bin\jar.exe" cf "$out\classes.jar" -C "$out\classes" .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }

Write-Host '[6/9] d8 dex'
& "$bt\d8.bat" --min-api 26 --output "$out\dex" --lib $ajar "$out\classes.jar"
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '[7/9] add classes.dex to apk'
Push-Location "$out\dex"
& "$jdk\bin\jar.exe" uf "$out\base.apk" classes.dex
Pop-Location
if ($LASTEXITCODE -ne 0) { throw 'jar uf failed' }

Write-Host '[8/9] zipalign'
& "$bt\zipalign.exe" -p -f 4 "$out\base.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '[9/9] sign'
$alias = if ($env:WLZ_KEY_ALIAS) { $env:WLZ_KEY_ALIAS } else { 'wlz' }
if ($env:WLZ_KEYSTORE) {
    $ks   = $env:WLZ_KEYSTORE
    $pass = $env:WLZ_KEYSTORE_PASS
    if (-not $pass) { throw 'WLZ_KEYSTORE is set but WLZ_KEYSTORE_PASS is empty' }
} else {
    $ks   = "$out\debug.jks"
    $pass = 'androiddebug'
    if (-not (Test-Path $ks)) {
        & "$jdk\bin\keytool.exe" -genkeypair -keystore $ks -storepass $pass `
            -keypass $pass -alias $alias -keyalg RSA -keysize 2048 -validity 10000 `
            -dname "CN=WLZ TempRoot Helper Debug, OU=Local, O=Personal, L=CN, S=CN, C=CN" | Out-Null
    }
}
$final = "$base\WLZ-TempRoot-Helper.apk"
& "$bt\apksigner.bat" sign --ks $ks --ks-pass "pass:$pass" `
    --key-pass "pass:$pass" --out $final "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

& "$bt\apksigner.bat" verify --verbose --print-certs $final
& "$bt\aapt.exe" dump badging $final | Select-String -Pattern "package:|application-label:|sdkVersion:|targetSdkVersion:"
"BUILD_OK => $final ($((Get-Item $final).Length) bytes)"
