#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Issue #57 · 滑档重跑对照实验：规则复核脚本（独立于后端引擎，不读数据库）。

用法（仓库根目录）：
    python docs/experiments/tools/verify_rerun.py

做的事：
  1. 读 docs/experiments/compare-*.json 与 runs/*.json（引擎实际输出存档）；
  2. 按 docs/rules.md v2.0 独立重算每条规则约束（R-L01~L05 / R-E02~E04 / R-B06 / R-H01）；
  3. 对波及考生逐个给出规则归因（不是"看起来没问题"）；
  4. 用 docs/walkthrough/tools/refrun.py（E 的独立参考核算器）对变体输入重算，
     与 B 引擎的录取集合对拍。
退出码 0 = 全部通过；1 = 有断言失败。
"""

import csv
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
EXP = ROOT / "docs" / "experiments"
REFRUN = ROOT / "docs" / "walkthrough" / "tools" / "refrun.py"

checks = 0
failures = []


def check(cond, msg):
    global checks
    checks += 1
    if not cond:
        failures.append(msg)
        print("  [FAIL]", msg)


def note(msg):
    print("  [ OK ]", msg)


def load(p):
    return json.loads(Path(p).read_text(encoding="utf-8"))


def band(score, g1, delta, L):
    """R-B04/B05/B06：梯度归属；低于 L 返回 None。"""
    if score < L:
        return None
    if score >= g1:
        return 1
    lvl, hi = 2, g1
    while True:
        lo = hi - delta
        if lo <= L:
            return lvl
        if score >= lo:
            return lvl
        hi, lvl = lo, lvl + 1


def verify_run(run_file, dataset_file, label):
    run = load(run_file)
    ds = load(dataset_file)
    g1, delta, L = ds["params"]["G1"], ds["params"]["delta"], ds["params"]["L"]
    students = {s["studentId"]: s for s in ds["students"]}
    choices = {}
    for c in ds["choices"]:
        choices.setdefault(c["studentId"], {})[(c["batch"], c["order"])] = c["schoolId"]
    plans = {p["planId"]: p for p in ds["plans"]}
    # 余额行元数据：planId -> (initialQuota, juniorId)
    bal_meta = {}
    for p in ds["plans"]:
        if p["batch"] == 2 and p.get("juniorId") is None:
            continue  # 二批父计划不产生余额行
        if p["initialQuota"] > 0 or (p["batch"] == 2 and p.get("juniorId") is not None):
            bal_meta[p["planId"]] = (p["initialQuota"], p.get("juniorId"))

    print(f"== 复核 {label}（{Path(run_file).name}）")
    check(run["params"] == {"g1": g1, "delta": delta, "l": L}, f"{label}: params 与数据集不一致")

    # 1) 逐考生：R-L01 每人最多一次；R-L03 录取对应有效志愿；R-B06 低于 L 不录取
    admitted = {}
    for st in run["students"]:
        sid = st["studentId"]
        if st["admitted"]:
            adm = st["admission"]
            check(sid not in admitted, f"{label}: R-L01 重复录取 {sid}")
            admitted[sid] = adm
            key = (adm["batch"], adm["choiceOrder"])
            check(choices.get(sid, {}).get(key) == adm["schoolId"],
                  f"{label}: R-L03 {sid} 录取志愿不在其志愿表中")
            if adm["batch"] == 1:
                check(adm["gradLevel"] == 0, f"{label}: R-F04 一批录取 {sid} 的梯度应为 0")
            else:
                check(adm["gradLevel"] == band(st["score"], g1, delta, L),
                      f"{label}: {sid} 录取梯度与 R-B04 不一致")
            check(plans[adm["planId"]]["batch"] == adm["batch"],
                  f"{label}: {sid} 录取计划批次不一致")
            check(band(st["score"], g1, delta, L) is not None,
                  f"{label}: R-B06 {sid} 低于 L 却被录取")
        else:
            check(st["admission"] is None, f"{label}: {sid} 未录取却带 admission")

    # 2) 计划余额守恒（R-L02 / R-L04 / R-H06 / R-L05）
    total_adm = 0
    for p in run["plans"]:
        pid, jid = p["planId"], p.get("juniorId")
        ids = [sid for sid, a in admitted.items() if a["planId"] == pid and a.get("juniorId") == jid]
        check(p["admittedCount"] == len(ids), f"{label}: R-L05 计划 {pid} 已录数≠明细")
        # R-L04：初始名额＋转入−转出＝已录取人数＋剩余人数（转出项不可缺，v1.1）
        tout = p.get("transferredOut", 0)
        check(p["remaining"] == p["initialQuota"] + p["transferredIn"] - tout - p["admittedCount"],
              f"{label}: R-L04 计划 {pid} 余额不守恒")
        check(p["remaining"] >= 0, f"{label}: R-L02 计划 {pid} 超额录取")
        check(p["initialQuota"] == bal_meta[pid][0], f"{label}: 计划 {pid} 初始名额与输入不一致")
        total_adm += p["admittedCount"]
    check(total_adm == len(admitted), f"{label}: R-L05 计划录取合计≠考生录取数")
    check(run["summary"]["admittedCount"] == len(admitted), f"{label}: R-L05 汇总录取数不一致")
    check(run["summary"]["unadmittedCount"] == len(students) - len(admitted),
          f"{label}: R-L05 汇总未录取数不一致")

    # 3) 投档日志：轮次顺序（R-E02/E03）、轮次内排序（R-E04）、当时余额连续
    logs = []
    for st in run["students"]:
        for t in st["trace"]:
            rec = dict(t)
            rec["studentId"] = st["studentId"]
            rec["score"] = st["score"]
            rec["tieRank"] = st["tieRank"]
            logs.append(rec)
    logs.sort(key=lambda x: x["seq"])
    check([l["seq"] for l in logs] == list(range(1, len(logs) + 1)),
          f"{label}: 日志 seq 必须从 1 连续递增")

    # 余额连续：按 seq 重放。结转只会转入三批计划、且发生在三批投档之前（R-H02/H03），
    # 所以对三批计划把转入额计入初始余额即可与日志的「当时余额」逐条对拍。
    running = {pid: meta[0] + sum(t["amount"] for t in run.get("transfers", [])
                                   if t["toPlanId"] == pid)
               for pid, meta in bal_meta.items()}
    for l in logs:
        if l["action"] == "录取":
            running[l["planId"]] -= 1
        check(l["planId"] in running, f"{label}: 日志引用了不存在的余额行 planId={l['planId']}")
        if l["planId"] in running:
            check(l["balanceAfter"] == running[l["planId"]],
                  f"{label}: 日志 seq={l['seq']} 当时余额={l['balanceAfter']}，按重放应为 {running[l['planId']]}")

    # 轮次坐标非降（同批内 grad 升序、同 grad 内 order 升序）——第一批 grad=0 单独成段
    last = {}
    for l in logs:
        b = l["batch"]
        key = (l["gradLevel"], l["choiceOrder"]) if b != 1 else (0, 1)
        if b in last:
            check(key >= last[b], f"{label}: R-E02/E03 批次 {b} 轮次倒序：{last[b]} → {key} (seq={l['seq']})")
        last[b] = key

    # 同轮次同计划内必须按 总分降序→同分序号升序 处理（R-E04）
    groups = {}
    for l in logs:
        groups.setdefault((l["batch"], l["gradLevel"], l["choiceOrder"], l["planId"]), []).append(l)
    for key, g in groups.items():
        if key[0] == 1:
            # 第一批先按资格/控制线筛候选（筛掉的先写 skip 日志，OPEN-05 裁决），再按考核排名录取，
            # 不走梯度、不按分数排序（R-F01/F04）→ 不做「录取在跳过之前」与分数序检查。
            continue
        ordered = sorted(g, key=lambda x: x["seq"])
        keys = [(x["score"], -x["tieRank"]) for x in ordered]
        check(keys == sorted(keys, reverse=True),
              f"{label}: R-E04 轮次 {key[:3]} 计划 {key[3]} 内顺序不是总分降序/同分序号升序")
        # 录取必须在跳过之前（名额满后其余记跳过）
        acts = [x["action"] for x in ordered]
        if "录取" in acts and "跳过" in acts:
            first_skip = acts.index("跳过")
            check(all(a == "跳过" for a in acts[first_skip:]),
                  f"{label}: 轮次 {key[:3]} 计划 {key[3]} 出现「跳过之后又录取」")
        # 录取者分数不得低于同轮次被跳过者
        adm_scores = [x["score"] for x in ordered if x["action"] == "录取"]
        skip_scores = [x["score"] for x in ordered if x["action"] == "跳过"]
        if adm_scores and skip_scores:
            check(min(adm_scores) >= max(skip_scores),
                  f"{label}: 轮次 {key[:3]} 计划 {key[3]} 出现低分录取/高分跳过")

    return run, ds, admitted, logs


def verify_compare(cmp_file, runA, runB):
    cmp = load(cmp_file)
    check(cmp["code"] == 0 and cmp["message"] == "ok", f"{Path(cmp_file).name}: 外层响应包不符合契约")
    data = cmp["data"]
    check(data["runA"]["runId"] == runA["runId"] and data["runB"]["runId"] == runB["runId"],
          "compare: runA/runB runId 对不上两次 run 存档")
    check(data["runA"]["runId"] != data["runB"]["runId"], "compare: 两次 run 的 runId 必须分开")

    A, B = {}, {}
    for st in runA["students"]:
        A[st["studentId"]] = (
            (st["admission"]["batch"], st["admission"]["planId"], st["admission"]["choiceOrder"])
            if st["admitted"] else None)
    for st in runB["students"]:
        B[st["studentId"]] = (
            (st["admission"]["batch"], st["admission"]["planId"], st["admission"]["choiceOrder"])
            if st["admitted"] else None)
    changed = sorted([sid for sid in A if A[sid] != B[sid]])
    got = sorted([d["studentId"] for d in data["diffStudents"]])
    check(changed == got, f"compare: diffStudents 应等于实际去向变化集合 {changed}，实际 {got}")
    check(data["unchangedCount"] == len(A) - len(changed),
          f"compare: unchangedCount 应为 {len(A) - len(changed)}")
    for d in data["diffStudents"]:
        check(all(k in d for k in ("studentId", "name", "runA结果", "runB结果", "变化说明")),
              f"compare: diffStudents[{d.get('studentId')}] 缺契约字段")

    # planDiff：与两次 run 的余额行比对（人数/余额/录取归属有差才列）
    pa = {(p["planId"], p.get("juniorId")): p for p in runA["plans"]}
    pb = {(p["planId"], p.get("juniorId")): p for p in runB["plans"]}
    diff_plans = []
    for k, a in pa.items():
        b = pb.get(k)
        if b is None:
            diff_plans.append(k)
            continue
        if (a["admittedCount"], a["remaining"], a["transferredIn"], a["admittedStudentIds"]) != \
           (b["admittedCount"], b["remaining"], b["transferredIn"], b["admittedStudentIds"]):
            diff_plans.append(k)
    got_plans = sorted([(d["planId"], d.get("juniorId")) for d in data["planDiff"]])
    check(sorted(diff_plans) == got_plans, f"compare: planDiff 应为 {sorted(diff_plans)}，实际 {got_plans}")
    return cmp, data


def refrun_admissions(dataset_file):
    """用 E 的独立参考核算器 refrun.py 重算输入，返回 {考生号: (批次, 计划, 志愿序号)}。"""
    with tempfile.TemporaryDirectory() as td:
        out_csv = Path(td) / "out.csv"
        res = subprocess.run([sys.executable, str(REFRUN), str(dataset_file), "--csv", str(out_csv)],
                             capture_output=True, text=True, encoding="utf-8")
        if res.returncode != 0:
            raise RuntimeError(f"refrun.py 失败：{res.stderr}\n{res.stdout}")
        rows = list(csv.DictReader(out_csv.read_text(encoding="utf-8-sig").splitlines()))
    adm = {}
    for r in rows:
        if r["记录类型"] == "投档" and r["动作"] == "录取":
            adm[r["考生号"]] = (int(r["批次"]), int(r["计划编号"]), int(r["志愿轮次"]))
    return adm


def engine_admissions(run):
    adm = {}
    for st in run["students"]:
        if st["admitted"]:
            a = st["admission"]
            adm[st["studentId"]] = (a["batch"], a["planId"], a["choiceOrder"])
    return adm


def verify_variant_only_changed(base_file, variant_file, target_sid, label):
    """核验"只改主角志愿表，其余全部不动"：除该生 choices 外，所有 JSON 字段逐项相等。"""
    base, var = load(base_file), load(variant_file)
    print(f"== 变体最小改动核验：{label}（仅改 {target_sid} 的志愿表）")
    for k in base:
        if k == "choices":
            continue
        check(base[k] == var.get(k), f"{label}: 变体改动了非志愿字段 {k}")
    check(set(base.keys()) == set(var.keys()), f"{label}: 变体增删了顶层字段")
    others_base = [c for c in base["choices"] if c["studentId"] != target_sid]
    others_var = [c for c in var["choices"] if c["studentId"] != target_sid]
    check(others_base == others_var, f"{label}: 除 {target_sid} 外其他考生的志愿被改动")
    check([c for c in base["choices"] if c["studentId"] == target_sid]
          != [c for c in var["choices"] if c["studentId"] == target_sid],
          f"{label}: {target_sid} 的志愿未发生改动")
    note(f"{label}：除 {target_sid} 的 choices 外，其余 {len(others_base)} 条他生志愿与全部字段逐项一致")


def main():
    # ---------------- 主实验：SC-02 ----------------
    sc02_base = ROOT / "docs/dataset/scenes/sc-02.json"
    sc02_var = EXP / "data/sc-02-variant-conservative.json"
    verify_variant_only_changed(sc02_base, sc02_var, "S02", "SC-02")
    runA, ds, admA, logsA = verify_run(EXP / "runs/sc-02-run-before.json", sc02_base, "SC-02 滑档前")
    runB, _, admB, logsB = verify_run(EXP / "runs/sc-02-run-after.json", sc02_var, "SC-02 滑档后")
    cmp, data = verify_compare(EXP / "compare-sc-02-slip-rerun.json", runA, runB)

    print("== 主实验 SC-02：规则归因（波及考生逐个验证）")
    engA, engB = engine_admissions(runA), engine_admissions(runB)
    # 主角：基线两志愿全落空；变体第 1 志愿录取
    check("S02" not in admA, "SC-02 基线：主角刘子谦 S02 应未录取（滑档）")
    check(engA.get("S01") == (3, 1301, 1), "SC-02 基线：S01 张一诺应三批 101 第1志愿录取")
    check(engA.get("S03") == (3, 1303, 1), "SC-02 基线：S03 黄嘉懿应三批 103 第1志愿录取")
    t_s02_a = [l for l in logsA if l["studentId"] == "S02"]
    check([(l["batch"], l["gradLevel"], l["choiceOrder"], l["planId"], l["reason"]) for l in t_s02_a]
          == [(3, 2, 1, 1303, "名额已满"), (3, 2, 2, 1301, "名额已满")],
          "SC-02 基线：S02 应依次在 103→101 两个志愿均被「名额已满」跳过")
    check(engB.get("S02") == (3, 1301, 1), "SC-02 变体：主角 S02 应三批 101 第1志愿录取（避免滑档）")
    check("S01" not in admB, "SC-02 变体：S01 张一诺应未录取（被挤掉）")
    check(engB.get("S03") == (3, 1303, 1), "SC-02 变体：S03 黄嘉懿应仍录取（未波及）")

    # S01 被挤掉的三步规则链：同轮次同校 → R-E04 分数高者先 → R-L02 余额 0 → 无后续志愿
    tb = {l["seq"]: l for l in logsB}
    ordered_b = [l for l in logsB if (l["batch"], l["gradLevel"], l["choiceOrder"], l["planId"]) == (3, 2, 1, 1301)]
    check([(l["studentId"], l["score"], l["action"], l["balanceAfter"]) for l in ordered_b]
          == [("S02", 700, "录取", 0), ("S01", 690, "跳过", 0)],
          "SC-02 变体：101 在 (三批,梯度2,志愿1) 轮次应先录 S02(700) 再跳过 S01(690)")
    check(all(l["reason"] == "名额已满" for l in ordered_b if l["action"] == "跳过"),
          "SC-02 变体：S01 跳过原因应为「名额已满」")
    s01_choices = [(c["batch"], c["order"], c["schoolId"]) for c in load(sc02_var)["choices"] if c["studentId"] == "S01"]
    check(s01_choices == [(3, 1, 101)], "SC-02：S01 只有三批 101 一个志愿，101 满额后无路可走 → 未录取符合规则")
    # 主角变体为何录取：101 在第 1 志愿轮次只剩 1 个名额，S02(700) > S01(690) → R-E04 排第一
    s02_choices_var = [(c["batch"], c["order"], c["schoolId"]) for c in load(sc02_var)["choices"] if c["studentId"] == "S02"]
    check(sorted(s02_choices_var) == [(3, 1, 101), (3, 2, 103)], "SC-02 变体：主角志愿表应为 ①101 ②103")
    # 两志愿基线落空规则链：103 被 705 黄嘉懿（同轮次高分）占满；101 被 690 张一诺（第1志愿轮次先处理）占满
    check([(l["studentId"], l["score"], l["action"]) for l in
           sorted([l for l in logsA if (l["batch"], l["gradLevel"], l["choiceOrder"], l["planId"]) == (3, 2, 1, 1303)],
                  key=lambda x: x["seq"])]
          == [("S03", 705, "录取"), ("S02", 700, "跳过")],
          "SC-02 基线：103 在 (三批,梯度2,志愿1) 由黄嘉懿(705)先录，刘子谦(700)跳名额已满")
    check([(l["studentId"], l["score"], l["action"]) for l in
           sorted([l for l in logsA if (l["batch"], l["gradLevel"], l["choiceOrder"], l["planId"]) == (3, 2, 2, 1301)],
                  key=lambda x: x["seq"])]
          == [("S02", 700, "跳过")],
          "SC-02 基线：101 在志愿 1 轮次已被张一诺占满，刘子谦志愿 2 轮次轮到 101 时余额 0")

    # 与 E 的独立参考核算器对拍（baseline + variant）
    for name, ds_file, run in (("SC-02 基线", sc02_base, runA), ("SC-02 变体", sc02_var, runB)):
        ref = refrun_admissions(ds_file)
        check(ref == engine_admissions(run), f"{name}: B 引擎录取集合 ≠ E refrun.py 独立重算结果")
        note(f"{name}：B 引擎 vs E refrun.py 独立重算 → 录取集合完全一致（{len(ref)} 人）")

    # ---------------- 边界对照：DS-00 ----------------
    ds00_base = ROOT / "docs/dataset/ds-00.json"
    ds00_var = EXP / "data/ds-00-variant-conservative.json"
    verify_variant_only_changed(ds00_base, ds00_var, "S19", "DS-00")
    dA, ds0, admDA, logsDA = verify_run(EXP / "runs/ds-00-run-before.json", ds00_base, "DS-00 滑档前")
    dB, _, admDB, logsDB = verify_run(EXP / "runs/ds-00-run-after.json", ds00_var, "DS-00 滑档后")
    cmp0, data0 = verify_compare(EXP / "compare-ds-00-slip-rerun.json", dA, dB)

    print("== 边界对照 DS-00：低于 L 型滑档")
    L0 = ds0["params"]["L"]
    s19 = [s for s in ds0["students"] if s["studentId"] == "S19"][0]
    check(s19["score"] < L0, "DS-00：S19 分数应低于 L")
    check("S19" not in admDA and "S19" not in admDB, "DS-00：S19 两次运行均应未录取")
    check(not [l for l in logsDA if l["studentId"] == "S19"]
          and not [l for l in logsDB if l["studentId"] == "S19"],
          "DS-00：S19 低于 L 不参与投档、不写 skip 日志（R-B06 + FAQ-04）")
    check(adDA_eq := (admDA == admDB), "DS-00：补齐志愿后其余 18 人录取集合应完全不变")
    for name, ds_file, run in (("DS-00 基线", ds00_base, dA), ("DS-00 变体", ds00_var, dB)):
        ref = refrun_admissions(ds_file)
        check(ref == engine_admissions(run), f"{name}: B 引擎录取集合 ≠ E refrun.py 独立重算结果")
        note(f"{name}：B 引擎 vs E refrun.py 独立重算 → 录取集合完全一致（{len(ref)} 人）")

    # ---------------- 汇总 ----------------
    print()
    print(f"复核断言总数：{checks}，失败：{len(failures)}")
    print("主实验 SC-02：diff 考生 =", [(d['studentId'], d['name']) for d in data['diffStudents']],
          "；unchangedCount =", data["unchangedCount"], "；planDiff =", len(data["planDiff"]))
    print("边界对照 DS-00：diff 考生 =", data0["diffStudents"], "；unchangedCount =", data0["unchangedCount"])
    if failures:
        print("\n失败明细：")
        for f in failures:
            print(" -", f)
        return 1
    print("结论：规则复核全部通过；波及考生变化可由规则逐条推出，且与独立参考核算器一致 → 不是引擎不一致。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
