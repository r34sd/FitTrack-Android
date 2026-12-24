# Creates your own signing key for FitTrack. Run it once, in a normal PowerShell window.
# The key goes in a folder outside the project, so it can't end up on GitHub.
param(
    [string]$KeyDir = "$env:USERPROFILE\.fittrack-signing",
    [string]$JavaHome = "C:\Program Files\Android\Android Studio\jbr",
    [securestring]$Password
)
$ErrorActionPreference = 'Stop'
$key = Join-Path $KeyDir 'fittrack.p12'
if (Test-Path $key) { Write-Host "You already have a key at $key. Nothing was changed."; exit 1 }

function Get-PlainText([securestring]$s) { (New-Object System.Net.NetworkCredential('', $s)).Password }

if (-not $Password) {
    Write-Host "Choose a password for your FitTrack signing key."
    Write-Host "Use at least 12 letters, numbers or symbols from an English keyboard."
    Write-Host "Save it in your password manager first: nobody can recover it for you."
    Write-Host ""
}
while ($true) {
    $first = if ($Password) { $Password } else { Read-Host 'Password (nothing appears as you type)' -AsSecureString }
    $plain = Get-PlainText $first
    $problem = $null
    if ($plain -cnotmatch '^[\x21-\x7E]{12,}$') { $problem = 'Use at least 12 characters, with no spaces or accented letters.' }
    elseif (-not $Password -and $plain -cne (Get-PlainText (Read-Host 'Same password again' -AsSecureString))) { $problem = "The two passwords don't match." }
    if (-not $problem) { break }
    if ($Password) { throw $problem }
    Write-Host "$problem Try again.`n"
}

New-Item -ItemType Directory -Force $KeyDir | Out-Null
$env:FITTRACK_KEY_PASSWORD = $plain
try {
    & "$JavaHome\bin\keytool.exe" -genkeypair -keystore $key -storetype PKCS12 -alias fittrack -keyalg RSA -keysize 4096 `
        -validity 36500 -dname 'CN=SA Brothers, O=SA Brothers' '-storepass:env' FITTRACK_KEY_PASSWORD
    if ($LASTEXITCODE -ne 0) { throw 'The key could not be created.' }
} finally { $env:FITTRACK_KEY_PASSWORD = $null; $plain = $null }

# Lets sign-release.ps1 use the key. Encrypted by Windows: only this account on this computer can read it.
ConvertFrom-SecureString $first | Set-Content -Encoding ascii (Join-Path $KeyDir 'password.dpapi')
# Phones that installed earlier versions also need the old test key.
Copy-Item "$env:USERPROFILE\.android\debug.keystore" (Join-Path $KeyDir 'old-test-key.keystore')

Write-Host "`nYour signing key is ready: $key"
Write-Host "Back up these two files somewhere other than this computer:"
Write-Host "  fittrack.p12"
Write-Host "  old-test-key.keystore"
