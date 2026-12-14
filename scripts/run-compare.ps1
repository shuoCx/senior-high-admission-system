param(
    [ValidateSet('auto', 'reference', 'fake')]
    [string]$Engine = 'auto',
    [string]$OutDir = '',
    [string]$DataDir = ''
)

# 12 场景自动对照流水线（F · W15 #40）
# 用法（仓库根目录）：
#   scripts\run-compare.bat                      # 默认 auto：B 的 RealEngineAdapter 不存在时输出阻塞版报告
#   scripts\run-compare.bat -Engine reference    # 用 F 的 FakeEngine 自检流水线（不是 B 的验收）
#   scripts\run-compare.ps1 -OutDir D:\tmp\compare -DataDir D:\...\docs\dataset

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root 'backend'
$mvnCommand = Get-Command mvn -ErrorAction SilentlyContinue
if (-not $mvnCommand) {
    Write-Error '未找到 mvn：请先按 README 安装 Maven 并加入 PATH。'
    exit 2
}
if (-not $OutDir) {
    $OutDir = Join-Path $backend 'target\compare-report'
}
if ($DataDir) {
    $DataDir = (Resolve-Path -LiteralPath $DataDir).Path
}

$cliArgs = @('--engine', $Engine, '--out', $OutDir)
if ($DataDir) {
    $cliArgs += @('--data', $DataDir)
}
$execArgs = ($cliArgs | ForEach-Object {
    if ($_ -match '\s') { '"' + $_ + '"' } else { $_ }
}) -join ' '

$mvnArgs = @(
    '-q', '-B', '-DskipTests', 'test-compile', 'exec:java',
    '-Dexec.classpathScope=test',
    '-Dexec.mainClass=com.gzhu.admission.testsupport.ScenarioCompareCli',
    "-Dexec.args=$execArgs"
)

$statusFile = Join-Path $OutDir 'exit-code.txt'
if (Test-Path -LiteralPath $statusFile) {
    Remove-Item -LiteralPath $statusFile -Force
}

Push-Location $backend
try {
    & $mvnCommand.Source @mvnArgs
    $mvnExit = $LASTEXITCODE
} finally {
    Pop-Location
}
# mvn exec:java 会把 System.exit 吞成 1；以 CLI 写出的 exit-code.txt 还原真实退出码
if (Test-Path -LiteralPath $statusFile) {
    $raw = (Get-Content -LiteralPath $statusFile -Raw).Trim()
    if ($raw -match '^\d+$') {
        exit [int]$raw
    }
}
exit $mvnExit

