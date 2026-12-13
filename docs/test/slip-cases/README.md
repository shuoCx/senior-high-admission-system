# 滑档两案例（H · 测试③）

对应 Issue #22：滑档两案例构造与人工推演。

| 文件 | 说明 |
|---|---|
| [`slip-cases.md`](slip-cases.md) | 主文档：两案例逐轮人工推演、同梯度反例机理、三组变体 diff、预期结果与不变量自检 |
| [`inverted-compare.md`](inverted-compare.md) | 倒挂分析 + `stats/inverted-compare` 端点字段确认（回复 Issue #22 第二项验收） |
| `data/baseline.json` | 基线数据：32 考生 / 2 初中 / 4 高中 / 8 计划，案例一 + 案例二同处一次运行 |
| `data/variant-a1.json` | 变体 A1：仅改秦朗三批志愿顺序 |
| `data/variant-b1.json` | 变体 B1：仅改高博文三批志愿顺序 |
| `data/variant-b2.json` | 变体 B2：仅改高博文四批志愿 |
| `data/load-*.sql` | 对应 MySQL 入库脚本，字段与 `docs/database/database-design.md` 13 张表一致 |
| `expected/run-*.json` | 四次运行的预期结果：录取顺序、余额、结转、未录取、不变量自检 |
| `expected/diff-summary.json` | 三组变体的逐考生 diff（滑档对照实验的判据） |
| `tools/refsim.py` | H 自写参考核算器，**仅用于推演算术复核**，不进入被测系统 |

## 一句话结论

1. **案例一（秦朗 630）**：三批未录取（名额已满）→ 四批 H103 录取，属「某批次未录取」。
2. **案例二（高博文 626）**：一/二/三/四批逐批落选，属「全程未录取」；其中一批因 626 ≤ 控制线 660 落选，真实触发裁决 #1。
3. **同梯度反例**：601 分的许嘉禾（H101 第一志愿）在第四梯度第 1 志愿轮吃掉最后 1 个名额，630/628/626 三名同梯度考生（第二志愿）全部落选——**轮次先于分数**（R-E02/E03/R-E04）。
4. **调整志愿**：把 H101 提到第一志愿，秦朗/高博文即可录取，代价是许嘉禾由录取变未录取（A1/B1）；只改四批则只有高博文一人变化（B2，干净对照）。
5. **倒挂**：H101 倒挂 +59（滑档造成）、H102 倒挂 +4（小样本噪声），二批必须按初中拆解才能归因。

## 复现

```bash
# 入库（C 侧，字段与 13 张表一致）
mysql --default-character-set=utf8mb4 -uroot -p -e "source data/load-baseline.sql"

# 推演复核（H 侧）：对任一数据文件复算并与预期对答案
python tools/verify_run.py data/baseline.json    expected/run-baseline.json
python tools/verify_run.py data/variant-a1.json  expected/run-a1.json
python tools/verify_run.py data/variant-b1.json  expected/run-b1.json
python tools/verify_run.py data/variant-b2.json  expected/run-b2.json
```

`tools/refsim.py` 是核算器本体（按 R-B/E/F/G/H 实现梯度→志愿轮次→排序→退出→结转），
`tools/verify_run.py` 是命令行入口，输出「录取集合 / 计划余额」两处比对结果。
它**不是 B 的引擎**，也不进入 `backend/`，只用来证明这份推演没有算术错误。
