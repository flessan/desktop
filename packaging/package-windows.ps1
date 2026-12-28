# Package the native desktop executable into a Windows x64 ZIP.
# Usage: package-windows.ps1 <binary> <version> <out-zip>
param(
    [Parameter(Mandatory = $true)][string]$Binary,
    [Parameter(Mandatory = $true)][string]$Version,
    [Parameter(Mandatory = $true)][string]$Out
)
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Work = Join-Path ([System.IO.Path]::GetTempPath()) ("desktop-pkg-" + [guid]::NewGuid().ToString('N'))
$Dir = Join-Path $Work "desktop-$Version-windows-x64"
New-Item -ItemType Directory -Force -Path $Dir | Out-Null
try {
    Copy-Item $Binary (Join-Path $Dir 'desktop.exe')
    Copy-Item (Join-Path $Root 'apps/desktop/assets/desktop.ico') (Join-Path $Dir 'desktop.ico')
    $readme = @"
flessan/desktop $Version (windows-x64)

Manual install: extract this archive anywhere and run desktop.exe.
For a shortcut, use desktop.ico as the shortcut icon.

The executable is unsigned, so Windows SmartScreen may show a warning.

Project: https://github.com/flessan/desktop
"@
    Set-Content -Path (Join-Path $Dir 'README.windows.txt') -Value $readme -Encoding utf8
    $OutDir = Split-Path -Parent $Out
    if ($OutDir) { New-Item -ItemType Directory -Force -Path $OutDir | Out-Null }
    Compress-Archive -Path "$Dir\*" -DestinationPath $Out -Force
    Write-Host "packaged: $Out"
}
finally {
    Remove-Item -Recurse -Force $Work -ErrorAction SilentlyContinue
}
