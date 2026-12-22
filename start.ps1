#requires -version 5.1
# ---------------------------------------------------------------------------
# One-click launcher (Windows PowerShell 5.1)
#   Usage:
#     .\start.ps1                  # load small sample data (default)
#     .\start.ps1 -Profile large   # load 150k-scale data (sql/03-sample-data-large.sql)
#   1) check java / mvn / node / npm / mysql
#   2) run sql/01-schema.sql -> sql/02-init-data.sql -> sql/03-sample-data[-large].sql
#   3) start backend  : mvn -f backend/pom.xml spring-boot:run
#   4) start frontend : npm --prefix frontend install (first run) + run dev
#
# Database password: read from environment variable MYSQL_PWD.
# If MYSQL_PWD is not set, you are prompted with a masked (secure) input.
# No password is ever hard-coded in this file.
#
# Re-runnable: 01-schema uses IF NOT EXISTS and 03-sample-data starts with DELETE.
# ---------------------------------------------------------------------------
param(
    [ValidateSet('small', 'large')]
    [string]$Profile = 'small'
)

$ErrorActionPreference = 'Stop'

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

function Assert-Command {
    param([string]$Name, [string]$Hint)
    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Missing command '$Name'. $Hint"
    }
}

Assert-Command 'java'  'Install JDK 17 and add it to PATH.'
Assert-Command 'mvn'   'Install Maven and add it to PATH.'
Assert-Command 'node'  'Install Node.js 18+ and add it to PATH.'
Assert-Command 'npm'   'npm ships with Node.js; check your PATH.'
Assert-Command 'mysql' 'Install the MySQL 8 client and add it to PATH.'

# ---------------------------------------------------------------------------
# Database password (never hard-coded)
# ---------------------------------------------------------------------------
$DbPassword = $env:MYSQL_PWD
if ([string]::IsNullOrEmpty($DbPassword)) {
    $secure = Read-Host -AsSecureString -Prompt 'MySQL root password (input hidden)'
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try {
        $DbPassword = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    }
    finally {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}
if ([string]::IsNullOrEmpty($DbPassword)) {
    throw 'Empty MySQL password; export MYSQL_PWD or retry the prompt.'
}
$env:MYSQL_PWD = $DbPassword

function Invoke-SqlFile {
    param([string]$RelativePath)
    $full = Join-Path $Root $RelativePath
    if (-not (Test-Path -LiteralPath $full)) {
        throw "SQL file not found: $full"
    }
    # PowerShell does not support '<' redirection; use the mysql client 'source' command.
    $sourcePath = $full.Replace('\', '/')
    Write-Host "[sql] $RelativePath"
    & mysql --default-character-set=utf8mb4 -u root -e ('source "' + $sourcePath + '"')
    if ($LASTEXITCODE -ne 0) {
        throw "mysql failed on $RelativePath (exit code $LASTEXITCODE)"
    }
}

$DataSql = if ($Profile -eq 'large') { 'sql/03-sample-data-large.sql' } else { 'sql/03-sample-data.sql' }
if (-not (Test-Path -LiteralPath (Join-Path $Root $DataSql))) {
    throw "$DataSql not found. Generate it first (see README.md / docs/deploy.md; generator profile: $Profile)."
}

Write-Host "[data] profile=$Profile -> $DataSql"
Invoke-SqlFile 'sql/01-schema.sql'
Invoke-SqlFile 'sql/02-init-data.sql'
Invoke-SqlFile $DataSql

# ---------------------------------------------------------------------------
# Backend (background window keeps its logs visible)
# ---------------------------------------------------------------------------
Write-Host '[backend] mvn -f backend/pom.xml spring-boot:run'
Start-Process -FilePath 'cmd.exe' `
    -ArgumentList '/c', 'mvn -f backend/pom.xml spring-boot:run' `
    -WorkingDirectory $Root | Out-Null

# ---------------------------------------------------------------------------
# Frontend
# ---------------------------------------------------------------------------
if (-not (Test-Path -LiteralPath (Join-Path $Root 'frontend/node_modules'))) {
    Write-Host '[frontend] npm --prefix frontend install (first run)'
    & npm --prefix frontend install
    if ($LASTEXITCODE -ne 0) {
        throw "npm install failed (exit code $LASTEXITCODE)"
    }
}

Write-Host '[frontend] npm --prefix frontend run dev'
Start-Process -FilePath 'cmd.exe' `
    -ArgumentList '/c', 'npm --prefix frontend run dev' `
    -WorkingDirectory $Root | Out-Null

Write-Host ''
Write-Host '=== started ==='
Write-Host '  Frontend : http://localhost:5173'
Write-Host '  Backend  : http://localhost:8080/api/health'
Write-Host 'Close the two spawned console windows to stop the services.'
