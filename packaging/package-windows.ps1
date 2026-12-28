# Build both a portable Windows ZIP and a standard Windows Installer package.
# Usage: package-windows.ps1 <binary> <release-version> <out-zip> <out-msi> <numeric-msi-version>
param(
    [Parameter(Mandatory = $true)][string]$Binary,
    [Parameter(Mandatory = $true)][string]$Version,
    [Parameter(Mandatory = $true)][string]$OutZip,
    [Parameter(Mandatory = $true)][string]$OutMsi,
    [Parameter(Mandatory = $true)][string]$MsiVersion
)
$ErrorActionPreference = 'Stop'

if ($MsiVersion -notmatch '^\d{1,5}\.\d{1,5}\.\d{1,5}$') {
    throw "MSI version must contain three numeric fields (for example 0.1.123): $MsiVersion"
}
foreach ($part in $MsiVersion.Split('.')) {
    if ([int]$part -gt 65535) {
        throw "MSI version field exceeds the Windows Installer limit: $MsiVersion"
    }
}

$Root = Split-Path -Parent $PSScriptRoot
$Work = Join-Path ([System.IO.Path]::GetTempPath()) ("desktop-pkg-" + [guid]::NewGuid().ToString('N'))
$Dir = Join-Path $Work "desktop-$Version-windows-x64"
$ZipPath = [System.IO.Path]::GetFullPath($OutZip)
$MsiPath = [System.IO.Path]::GetFullPath($OutMsi)
$WixSource = Join-Path $PSScriptRoot "windows/desktop.wxs"

New-Item -ItemType Directory -Force -Path $Dir | Out-Null
try {
    if (-not (Test-Path $Binary -PathType Leaf)) {
        throw "Windows executable not found: $Binary"
    }
    if (-not (Get-Command wix -ErrorAction SilentlyContinue)) {
        throw "WiX CLI was not found. Install the pinned WiX Toolset before packaging."
    }
    if (-not (Test-Path $WixSource -PathType Leaf)) {
        throw "WiX source file is missing: $WixSource"
    }

    Copy-Item $Binary (Join-Path $Dir 'desktop.exe')
    Copy-Item (Join-Path $Root 'apps/desktop/assets/desktop.ico') (Join-Path $Dir 'desktop.ico')
    $readme = @"
flessan/desktop $Version (windows-x64)

Portable ZIP: extract this archive anywhere and run desktop.exe.
Installer: use the MSI package to install into Program Files and create a Start Menu shortcut.

The executable and installer are unsigned, so Windows may display a publisher or SmartScreen warning.

Project: https://github.com/flessan/desktop
"@
    Set-Content -Path (Join-Path $Dir 'README.windows.txt') -Value $readme -Encoding utf8

    $ZipDir = Split-Path -Parent $ZipPath
    $MsiDir = Split-Path -Parent $MsiPath
    if ($ZipDir) { New-Item -ItemType Directory -Force -Path $ZipDir | Out-Null }
    if ($MsiDir) { New-Item -ItemType Directory -Force -Path $MsiDir | Out-Null }

    Compress-Archive -Path (Join-Path $Dir '*') -DestinationPath $ZipPath -Force

    $WixArguments = @(
        'build',
        '-arch', 'x64',
        '-d', "ProductVersion=$MsiVersion",
        '-d', "PayloadDir=$Dir",
        $WixSource,
        '-pdbtype', 'none',
        '-o', $MsiPath
    )
    & wix @WixArguments
    if ($LASTEXITCODE -ne 0) {
        throw "WiX failed to build the MSI (exit code $LASTEXITCODE)."
    }
    if (-not (Test-Path $MsiPath -PathType Leaf) -or (Get-Item $MsiPath).Length -eq 0) {
        throw "WiX did not create a non-empty MSI at $MsiPath"
    }

    Write-Host "Packaged portable ZIP: $ZipPath"
    Write-Host "Packaged Windows installer: $MsiPath (MSI version $MsiVersion)"
}
finally {
    Remove-Item -Recurse -Force $Work -ErrorAction SilentlyContinue
}
