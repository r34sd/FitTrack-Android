# Signs the release APK with your own key (see create-signing-key.ps1).
# Phones that have a version signed with the old test key can still update without losing data:
# the APK carries proof that the old key handed over to the new one (Android 9 and later),
# and is also signed with the old key for Android 8.
param(
    [string]$Out,
    [string]$In = "$PSScriptRoot\..\app\build\outputs\apk\release\app-release.apk",
    [string]$KeyDir = "$env:USERPROFILE\.fittrack-signing",
    [string]$JavaHome = "C:\Program Files\Android\Android Studio\jbr",
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)
$ErrorActionPreference = 'Stop'
if (-not $Out) { throw 'Say where to save the signed APK, for example: -Out FitTrack.apk' }
$tools = Get-ChildItem "$Sdk\build-tools" -Directory | Where-Object Name -match '^[\d.]+$' | Sort-Object { [version]$_.Name } | Select-Object -Last 1
$old = "$KeyDir\old-test-key.keystore"
$new = "$KeyDir\fittrack.p12"
$lineage = "$KeyDir\lineage.bin"

function Invoke-ApkSigner {
    & "$JavaHome\bin\java.exe" --enable-native-access=ALL-UNNAMED -jar "$($tools.FullName)\lib\apksigner.jar" @args
    if ($LASTEXITCODE -ne 0) { throw "apksigner $($args[0]) failed." }
}

$env:FITTRACK_KEY_PASSWORD = (New-Object System.Net.NetworkCredential('', (Get-Content "$KeyDir\password.dpapi" | ConvertTo-SecureString))).Password
try {
    $oldKey = '--ks', $old, '--ks-key-alias', 'androiddebugkey', '--ks-pass', 'pass:android'
    $newKey = '--ks', $new, '--ks-key-alias', 'fittrack', '--ks-pass', 'env:FITTRACK_KEY_PASSWORD'
    if (-not (Test-Path $lineage)) { Invoke-ApkSigner rotate --out $lineage --old-signer @oldKey --new-signer @newKey }
    Invoke-ApkSigner sign @oldKey --next-signer @newKey --lineage $lineage --rotation-min-sdk-version 28 --v4-signing-enabled false --in $In --out $Out
} finally { $env:FITTRACK_KEY_PASSWORD = $null }
Invoke-ApkSigner verify --print-certs $Out
