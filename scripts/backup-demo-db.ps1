param(
    [string]$DbName = 'admission_db',
    [string]$User = 'root',
    [string]$Password = '',
    [string]$OutDir = '',
    [string]$MySqlBin = ''
)

# Demo database backup (mysqldump wrapper).
# Usage (repo root):
#   scripts\backup-demo-db.bat
#   scripts\backup-demo-db.ps1 -DbName admission_db -OutDir D:\tmp\backup
#
# Password resolution order: -Password parameter, then env DB_PASSWORD, then the
# `password:` line of backend\src\main\resources\application-local.yml, then 1234.
# Dump files land in <repo root>\backups\ with a timestamp, never overwriting.
#
# NOTE: this file is intentionally ASCII-only so that Windows PowerShell 5.1
# (which assumes ANSI when no BOM is present) cannot mangle it.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

if (-not $OutDir) {
    $OutDir = Join-Path $root 'backups'
}
if (-not (Test-Path -LiteralPath $OutDir)) {
    New-Item -ItemType Directory -Path $OutDir | Out-Null
}

# 1. locate mysqldump
$dump = $null
if ($MySqlBin) {
    $candidate = Join-Path $MySqlBin 'mysqldump.exe'
    if (Test-Path -LiteralPath $candidate) { $dump = $candidate }
}
if (-not $dump) {
    $cmd = Get-Command mysqldump -ErrorAction SilentlyContinue
    if ($cmd) { $dump = $cmd.Source }
}
if (-not $dump) {
    foreach ($guess in @(
            'D:\development\mysql-8.0.34-winx64\bin\mysqldump.exe',
            'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe')) {
        if (Test-Path -LiteralPath $guess) { $dump = $guess; break }
    }
}
if (-not $dump) {
    Write-Error 'mysqldump.exe not found. Pass -MySqlBin <dir> to locate it.'
    exit 2
}

# 2. resolve password
if (-not $Password) {
    if ($env:DB_PASSWORD) {
        $Password = $env:DB_PASSWORD
    }
    else {
        $localYml = Join-Path $root 'backend\src\main\resources\application-local.yml'
        if (Test-Path -LiteralPath $localYml) {
            $line = Select-String -LiteralPath $localYml -Pattern '^\s*password:\s*(\S+)\s*$' |
                Select-Object -First 1
            if ($line) {
                $value = $line.Matches[0].Groups[1].Value
                if ($value.StartsWith('${')) {
                    $Password = $env:DB_PASSWORD
                }
                else {
                    $Password = $value
                }
            }
        }
    }
}
if (-not $Password) { $Password = '1234' }

# 3. run mysqldump
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$outFile = Join-Path $OutDir ("{0}_{1}.sql" -f $DbName, $stamp)

$dumpArgs = @(
    "-u$User", "-p$Password",
    '--default-character-set=utf8mb4',
    '--single-transaction', '--routines', '--triggers', '--events',
    '--set-gtid-purged=OFF',
    ('--result-file=' + $outFile),
    $DbName
)

Write-Host ("Backing up {0} -> {1}" -f $DbName, $outFile)
# mysqldump prints a password warning on stderr; in Windows PowerShell 5.1 a
# native stderr line would be turned into a terminating error, so relax the
# error preference around the call and judge the result by the exit code.
$ErrorActionPreference = 'Continue'
& $dump @dumpArgs 2>&1 | ForEach-Object { Write-Host ("  {0}" -f $_) }
$dumpExit = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
if ($dumpExit -ne 0) {
    Write-Error ("mysqldump failed, exit code {0}" -f $dumpExit)
    exit $dumpExit
}

$size = [math]::Round((Get-Item -LiteralPath $outFile).Length / 1KB, 1)
Write-Host ("Backup done: {0} ({1} KB)" -f $outFile, $size)
exit 0
