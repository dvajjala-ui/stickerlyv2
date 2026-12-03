<#
.SYNOPSIS
  One-time: give GitHub Actions the Android release signing key, so every push publishes a signed APK.

.DESCRIPTION
  .github/workflows/release.yml signs the APK it publishes on the rolling `latest` release with the same key
  tools/release.ps1 uses (%USERPROFILE%\.stickerdock\release.jks + release.properties). That way a build downloaded
  from the README installs over an existing StickerDock release install.

  This script stores four repository secrets:
    ANDROID_KEYSTORE_BASE64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD
  With the GitHub CLI (`gh`, signed in) it sets them directly. Without it, it copies each value to the clipboard in
  turn and opens the "New secret" page so you can paste it. Nothing is printed to the console or written to disk.

  Anyone who can push workflow changes to the repository can use these secrets. Keep the repository's
  collaborators trusted.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\ci-signing.ps1
#>
param([string]$Repo = "dvajjala-ui/stickerlyv2")
$ErrorActionPreference = 'Stop'

$home_ = Join-Path $env:USERPROFILE '.stickerdock'
$jks = Join-Path $home_ 'release.jks'
$props = Join-Path $home_ 'release.properties'
if (-not (Test-Path $jks) -or -not (Test-Path $props)) {
    throw "No release key at $home_. Run tools\release.ps1 once (it creates the key) or restore your backup there."
}
$map = @{}
Get-Content $props | Where-Object { $_ -match '^\s*([^#=]+?)\s*=\s*(.*)$' } | ForEach-Object { $map[$Matches[1]] = $Matches[2].Trim() }
if (-not $map['store_password']) { throw "$props is missing store_password" }

$secrets = [ordered]@{
    ANDROID_KEYSTORE_BASE64   = [Convert]::ToBase64String([IO.File]::ReadAllBytes($jks))
    ANDROID_KEYSTORE_PASSWORD = $map['store_password']
    ANDROID_KEY_ALIAS         = $(if ($map['key_alias']) { $map['key_alias'] } else { 'stickerdock' })
    ANDROID_KEY_PASSWORD      = $(if ($map['key_password']) { $map['key_password'] } else { $map['store_password'] })
}

$gh = Get-Command gh -ErrorAction SilentlyContinue
if ($gh) {
    & $gh.Source auth status *> $null
    if ($LASTEXITCODE -eq 0) {
        foreach ($name in $secrets.Keys) {
            $secrets[$name] | & $gh.Source secret set $name --repo $Repo
            if ($LASTEXITCODE -ne 0) { throw "gh secret set $name failed" }
            Write-Host "Set $name"
        }
        Write-Host "Done. The next push to main publishes a signed APK." -ForegroundColor Green
        return
    }
    Write-Host "gh is installed but not signed in (run 'gh auth login'); falling back to the clipboard." -ForegroundColor Yellow
}

$page = "https://github.com/$Repo/settings/secrets/actions/new"
Write-Host "Each value goes to your clipboard in turn. On the page that opens: Name = the name shown, Secret = paste."
Start-Process $page
foreach ($name in $secrets.Keys) {
    Set-Clipboard -Value $secrets[$name]
    Write-Host ""
    Write-Host "Name: $name  (value is on the clipboard)" -ForegroundColor Cyan
    [void](Read-Host "Paste it on GitHub, click 'Add secret', open 'New repository secret' again, then press Enter here")
}
Set-Clipboard -Value " "
Write-Host "Done. Clipboard cleared. The next push to main publishes a signed APK." -ForegroundColor Green
