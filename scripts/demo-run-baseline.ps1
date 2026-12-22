# 一键演示脚本：备份 -> 重置 -> 导入 -> 投档
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\demo-run-baseline.ps1
#   powershell ... -Set B            # 导 B 套（考生 8 的志愿已改成 H002）
#   powershell ... -Port 8080 -G1 712 -Delta 40 -L 492
param(
  [ValidateSet('A', 'B')][string]$Set = 'A',
  [int]$Port = 8080,
  [int]$G1 = 712,
  [int]$Delta = 40,
  [int]$L = 492,
  [switch]$SkipBackup
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dataDir = Join-Path $root "docs\demo-data\$Set"
$api = "http://localhost:$Port/api"

function Say($msg) { Write-Host $msg }

# 1) 备份
if (-not $SkipBackup) {
  & (Join-Path $PSScriptRoot 'backup-demo-db.ps1') | Out-Null
  Say "[1/4] 备份完成 -> backups\"
} else {
  Say "[1/4] 跳过备份"
}

# 2) 重置（清 13 张表 + 运行时内存态）
$reset = Invoke-RestMethod -Uri "$api/demo/reset" -Method Post -TimeoutSec 120
if ($reset.code -ne 0) { throw "重置失败：$($reset.message)" }
Say "[2/4] 重置完成：清空 $($reset.data.tableCount) 张表 / $($reset.data.totalDeleted) 行"

# 3) 按固定顺序导入 13 个文件
$order = @(
  @{ e = 'schools-junior'; f = 'junior-schools.xlsx' },
  @{ e = 'schools-high';   f = 'high-schools.xlsx' },
  @{ e = 'students';       f = 'students.xlsx' },
  @{ e = 'qualifications'; f = 'qualifications.xlsx' },
  @{ e = 'plans';          f = 'plans-01.xlsx' },
  @{ e = 'plans';          f = 'plans-02.xlsx' },
  @{ e = 'plans';          f = 'plans-03.xlsx' },
  @{ e = 'plans';          f = 'plans-04.xlsx' },
  @{ e = 'plans';          f = 'plans-05.xlsx' },
  @{ e = 'plans';          f = 'plans-06.xlsx' },
  @{ e = 'plans';          f = 'plans-07.xlsx' },
  @{ e = 'plans';          f = 'plans-08.xlsx' },
  @{ e = 'choices';        f = 'choices.xlsx' }
)
$bad = 0
foreach ($o in $order) {
  $file = Join-Path $dataDir $o.f
  $raw = curl.exe -s -X POST -F "file=@$file" "$api/data/$($o.e)/import"
  $j = $raw | ConvertFrom-Json
  $errCount = if ($j.data -and $j.data.errorCount) { $j.data.errorCount } else { 0 }
  if ($j.code -ne 0 -or $errCount -gt 0) {
    $bad++
    Say ("      导入失败 {0}：code={1} errors={2}" -f $o.f, $j.code, $errCount)
  }
}
if ($bad -gt 0) { throw "有 $bad 个文件导入失败，脚本中止" }
Say "[3/4] $Set 套 13 个文件全部导入成功"

# 4) 跑一次投档
$body = @{ g1 = $G1; delta = $Delta; l = $L; dataVersion = 1 } | ConvertTo-Json
$run = Invoke-RestMethod -Uri "$api/runs" -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 300
if ($run.code -ne 0) { throw "投档失败：$($run.message)" }
Say ("[4/4] 运行 {0}（runId={1}）录取 {2} 人 / 未录取 {3} 人" -f $run.data.runNo, $run.data.runId, $run.data.admittedCount, $run.data.unadmittedCount)
