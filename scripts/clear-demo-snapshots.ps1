param(
    [string]$DbName = 'admission_db',
    [string]$User = 'root',
    [string]$Password = '',
    [string]$MySqlBin = '',
    [switch]$ResetIds,
    [switch]$Force
)

# Clear the three "run result snapshot" tables of the demo database.
# These tables are the ONLY data source of the compare page (对照实验).
#
# Usage (repo root):
#   scripts\clear-demo-snapshots.bat
#   scripts\clear-demo-snapshots.ps1 -Force
#   scripts\clear-demo-snapshots.ps1 -Force -ResetIds   # ids restart at #1 (demo only)
#
# Why this exists: the "重置演示数据" button (POST /api/demo/reset) deliberately keeps
# the snapshot tables so that an A-set run and a B-set run can be compared in one
# database (docs/rules.md). Leftover test snapshots therefore stay in the dropdown,
# and the compare page auto-selects the two newest ones -> "no difference" result.
#
# Password resolution order: -Password, env DB_PASSWORD, the `password:` line of
# backend\src\main\resources\application-local.yml, then 1234.
#
# NOTE: all functional strings are ASCII; Chinese appears in comments only.
# The file is saved as UTF-8 *with BOM* so that Windows PowerShell 5.1
# (which assumes ANSI for BOM-less files) renders the comments correctly.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$sqlFile = Join-Path $PSScriptRoot 'clear-demo-snapshots.sql'
if (-not (Test-Path -LiteralPath $sqlFile)) {
    Write-Error ("SQL file not found: {0}" -f $sqlFile)
    exit 2
}

# 0. never touch the 15w database by accident
if ($DbName -match 'large' -and -not $Force) {
    Write-Error ("Refusing to run against '{0}': this script is for the small demo database only. Re-run with -Force if you really mean it." -f $DbName)
    exit 3
}

# 1. locate the mysql client
$mysql = $null
if ($MySqlBin) {
    $candidate = Join-Path $MySqlBin 'mysql.exe'
    if (Test-Path -LiteralPath $candidate) { $mysql = $candidate }
}
if (-not $mysql) {
    $cmd = Get-Command mysql -ErrorAction SilentlyContinue
    if ($cmd) { $mysql = $cmd.Source }
}
if (-not $mysql) {
    foreach ($guess in @(
            'D:\development\mysql-8.0.34-winx64\bin\mysql.exe',
            'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe')) {
        if (Test-Path -LiteralPath $guess) { $mysql = $guess; break }
    }
}
if (-not $mysql) {
    Write-Error 'mysql.exe not found. Pass -MySqlBin <dir> to locate it.'
    exit 2
}

# 2. resolve password (same order as backup-demo-db.ps1)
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

# 3. show what is currently there
$listSql = "SELECT snapshot_run_id, run_id, IFNULL(data_label,'(no label)') AS data_label, admitted_count, unadmitted_count, captured_at FROM run_snapshot ORDER BY snapshot_run_id;"
Write-Host ("Snapshots currently in {0}:" -f $DbName)
$ErrorActionPreference = 'Continue'
& $mysql "-u$User" "-p$Password" '--default-character-set=utf8mb4' '-B' $DbName '-e' $listSql 2>&1 |
    ForEach-Object { Write-Host ("  {0}" -f $_) }
$ErrorActionPreference = 'Stop'

# 4. confirm
if (-not $Force) {
    $answer = Read-Host ("Delete ALL snapshots in {0}? Type yes to continue" -f $DbName)
    if ($answer -ne 'yes') {
        Write-Host 'Aborted, nothing was deleted.'
        exit 1
    }
}

# 5. run the SQL file (byte-exact redirect, so the UTF-8 comments survive)
$cmdLine = '"{0}" -u{1} -p{2} --default-character-set=utf8mb4 {3} < "{4}"' -f $mysql, $User, $Password, $DbName, $sqlFile
$ErrorActionPreference = 'Continue'
cmd.exe /c $cmdLine 2>&1 | ForEach-Object { Write-Host ("  {0}" -f $_) }
$exitCode = $LASTEXITCODE

# 6. optional: restart snapshot ids at #1 (breaks the "ids are never reused" rule, demo only)
if ($ResetIds -and $exitCode -eq 0) {
    $alterSql = 'ALTER TABLE run_snapshot_student AUTO_INCREMENT = 1; ALTER TABLE run_snapshot_plan AUTO_INCREMENT = 1; ALTER TABLE run_snapshot AUTO_INCREMENT = 1;'
    Write-Host 'Resetting AUTO_INCREMENT so the next snapshots become #1, #2 ...'
    & $mysql "-u$User" "-p$Password" '--default-character-set=utf8mb4' $DbName '-e' $alterSql 2>&1 |
        ForEach-Object { Write-Host ("  {0}" -f $_) }
    if ($LASTEXITCODE -ne 0) { $exitCode = $LASTEXITCODE }
}
$ErrorActionPreference = 'Stop'

if ($exitCode -ne 0) {
    Write-Error ("mysql failed, exit code {0}" -f $exitCode)
    exit $exitCode
}
Write-Host 'Snapshots cleared. The compare page will show the empty state until the next run.'
exit 0
