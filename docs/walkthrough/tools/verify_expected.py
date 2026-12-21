# -*- coding: utf-8 -*-
"""预期结果自检：只读 docs/expected-results/*.csv，不读生成脚本的内部状态。

为什么需要它：预期值由 E 推演得出，但 CSV 是排版产物——排版错了比算错更容易被忽略。
本脚本把 12 份 CSV 当成「黑盒数据」重新检查一遍，保证封版内容自身自洽：

  1. 每名考生最多 1 条录取记录（R-L01）
  2. 每计划 已录 与录取行数一致，且 初始+转入−转出−已录=剩余（R-L02/L04）
  3. 结转行：每来源计划 1 条；金额 = 明细之和；与去向计划「转入」一致（R-H03/H08）
  3b. 来源侧「转出」与结转流水一致（v1.1：二批按名额行×初中归属）
  4. 轮次坐标单调：批次不减；批次内 (grad, choice) 不减（R-E02/E03）
  5. 余额连续：录取后余额恰为上一次−1，跳过行余额不变（P3 契约「当时余额」）
  6. 汇总行：录取人数 = 录取行数；结转条数 = 结转行数（R-L05）

用法（仓库根目录）：
  python docs/walkthrough/tools/verify_expected.py
退出码 0 = 全部通过。
"""
import csv
import glob
import json
import os
import re
import sys

EXPECTED = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "expected-results"))
DATASET = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "dataset"))

RE_SETTLE = re.compile(r"初始 (\d+) 转入 (\d+) 转出 (\d+) 已录 (\d+)")
RE_TRANSFER = re.compile(r"来源 (\d+)，金额 (\d+)，明细 (.*)")
RE_DETAIL = re.compile(r"(J\d+) (\d+)")


def load_quota_parent_map(scene_id):
    """读数据集 JSON，返回 名额行planId -> 父计划planId。

    二批余额行按「高中×初中」拆在名额行编号上（如 1201/1202），
    而结转流水的来源记的是父计划（如 1200，FAQ-06 已裁决），
    故校验「转出量」时必须借助数据集 JSON 把名额行归属到父计划。
    """
    if scene_id == "DS-00":
        path = os.path.join(DATASET, "ds-00.json")
    else:
        path = os.path.join(DATASET, "scenes", scene_id.lower() + ".json")
    if not os.path.exists(path):
        return {}
    try:
        data = json.load(open(path, encoding="utf-8"))
    except (ValueError, OSError):
        return {}
    out = {}
    for p in data.get("plans", []):
        if p.get("batch") == 2 and p.get("juniorId") and p.get("parentPlanId"):
            out[p["planId"]] = p["parentPlanId"]
    return out


def check(path):
    errs = []
    with open(path, encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))

    admissions = [r for r in rows if r["记录类型"] == "投档" and r["动作"] == "录取"]
    transfers = [r for r in rows if r["记录类型"] == "结转"]
    settles = [r for r in rows if r["记录类型"] == "计划结算"]
    summary = [r for r in rows if r["记录类型"] == "汇总"]
    votes = [r for r in rows if r["记录类型"] == "投档"]

    # 场景编号来自 CSV 的「场景」列，用于查数据集 JSON 里的名额行→父计划映射
    scene_id = (rows[0].get("场景") or "").strip() if rows else ""
    quota_parent = load_quota_parent_map(scene_id)

    # 1. R-L01 每人最多一条录取
    seen = {}
    for r in admissions:
        seen[r["考生号"]] = seen.get(r["考生号"], 0) + 1
    for sid, n in seen.items():
        if n > 1:
            errs.append("R-L01 重复录取 %s ×%d" % (sid, n))

    # 2. 余额守恒（R-L02/L04）
    if not settles:
        errs.append("缺少计划结算行")
    for s in settles:
        m = RE_SETTLE.search(s["原因"] or "")
        if not m:
            errs.append("结算行原因格式不符：计划 %s %r" % (s["计划编号"], s["原因"]))
            continue
        init, tin, tout, admitted = (int(m.group(1)), int(m.group(2)),
                                     int(m.group(3)), int(m.group(4)))
        remain = int(s["当时余额"])
        # R-L04：初始名额＋转入−转出＝已录取人数＋剩余人数（转出项不可缺）
        if init + tin - tout - admitted != remain:
            errs.append("R-L04 守恒破坏：计划 %s/%s %d+%d−%d−%d≠%d"
                        % (s["计划编号"], s["名额行初中"], init, tin, tout, admitted, remain))
        got = sum(1 for a in admissions
                  if a["计划编号"] == s["计划编号"] and a["名额行初中"] == s["名额行初中"])
        if got != admitted:
            errs.append("R-L02/L05 计划 %s/%s 结算已录 %d 但录取行 %d"
                        % (s["计划编号"], s["名额行初中"], admitted, got))

    # 3. 结转（R-H03/H08）
    to_sum = {}
    for t in transfers:
        m = RE_TRANSFER.search(t["原因"] or "")
        if not m:
            errs.append("结转行原因格式不符：%r" % (t["原因"],))
            continue
        amount = int(m.group(2))
        details = sum(int(x) for _, x in RE_DETAIL.findall(m.group(3)))
        if details and details != amount:
            errs.append("R-H03 结转金额 %d ≠ 明细之和 %d" % (amount, details))
        to_sum[t["计划编号"]] = to_sum.get(t["计划编号"], 0) + amount
    for plan, amount in to_sum.items():
        row = [s for s in settles if s["计划编号"] == plan and not s["名额行初中"]]
        if row:
            m = RE_SETTLE.search(row[0]["原因"])
            if m and int(m.group(2)) != amount:
                errs.append("R-L04 计划 %s 转入 %s ≠ 结转合计 %d" % (plan, m.group(2), amount))
    froms = [RE_TRANSFER.search(t["原因"]).group(1) for t in transfers
             if RE_TRANSFER.search(t["原因"])]
    if len(froms) != len(set(froms)):
        errs.append("R-H08 同一来源计划出现多条结转")

    # 3b. 来源侧转出量必须与结转流水一致（R-L04 转出项，v1.1）
    #     一批结转：来源计划行（无名额行初中）转出 = 结转金额
    #     二批结转：来源是父计划，余额行按名额行拆开，逐初中明细转出
    out_expected = {}
    for t in transfers:
        m = RE_TRANSFER.search(t["原因"] or "")
        if not m:
            continue
        src, amount, det = int(m.group(1)), int(m.group(2)), m.group(3)
        ds = RE_DETAIL.findall(det)
        if ds:
            for j, a in ds:
                out_expected[(src, j)] = out_expected.get((src, j), 0) + int(a)
        else:
            out_expected[(src, "")] = out_expected.get((src, ""), 0) + amount
    for s in settles:
        m = RE_SETTLE.search(s["原因"] or "")
        if not m:
            continue
        plan = int(s["计划编号"])
        junior = s["名额行初中"] or ""
        tout = int(m.group(3))
        # 二批的余额行是名额行（带初中），结转流水来源记的是父计划 → 借数据集 JSON 归父
        # 父计划上的转出量归属到其名下每个名额行的「初中」维度
        parent = quota_parent.get(plan)
        want = out_expected.get((parent, junior), 0) if parent is not None \
            else out_expected.get((plan, junior), 0)
        if tout != want:
            errs.append("R-L04 转出量不符：计划 %s/%s 转出 %d，结转流水应为 %d"
                        % (plan, junior, tout, want))
    # 4. 轮次坐标单调（R-E02/E03）
    last = (0, -1, -1)
    for r in votes:
        batch = int(r["批次"])
        key = (1, 0, 1) if batch == 1 else (batch, int(r["梯度"] or 0), int(r["志愿轮次"] or 0))
        if key < last:
            errs.append("R-E02/E03 轮次坐标逆序：%s 出现在 %s 之后" % (key, last))
        last = key

    # 5. 余额连续（P3「当时余额」口径）
    state = {}
    for r in votes:
        k = (r["计划编号"], r["名额行初中"])
        bal = int(r["当时余额"])
        if r["动作"] == "录取":
            if k in state and bal != state[k] - 1:
                errs.append("余额跳变：计划 %s/%s 上一步 %d，本次录取后 %d" % (k[0], k[1], state[k], bal))
            state[k] = bal
        else:
            if k in state and bal != state[k]:
                errs.append("跳过行余额变化：计划 %s/%s %d→%d" % (k[0], k[1], state[k], bal))
            state[k] = bal

    # 6. 汇总（R-L05）
    if len(summary) != 1:
        errs.append("汇总行应为 1 条，实际 %d" % len(summary))
    else:
        s = summary[0]
        if int(s["当时余额"]) != len(admissions):
            errs.append("汇总录取人数 %s ≠ 录取行 %d" % (s["当时余额"], len(admissions)))
        m = re.search(r"结转 (\d+) 条", s["原因"] or "")
        if m and int(m.group(1)) != len(transfers):
            errs.append("汇总结转条数 %s ≠ 结转行 %d" % (m.group(1), len(transfers)))

    return errs, len(votes), len(admissions), len(transfers)


def main():
    files = sorted(glob.glob(os.path.join(EXPECTED, "*.csv")))
    if not files:
        print("没找到 CSV：%s" % EXPECTED)
        return 1
    bad = 0
    print("%-16s %6s %6s %6s  %s" % ("文件", "投档行", "录取", "结转", "结果"))
    for f in files:
        errs, n_vote, n_adm, n_tr = check(f)
        if errs:
            bad += 1
        print("%-16s %6d %6d %6d  %s" % (os.path.basename(f), n_vote, n_adm, n_tr,
                                         "PASS" if not errs else "FAIL"))
        for e in errs:
            print("    - " + e)
    print("\n汇总：%d 个文件，%d 个失败" % (len(files), bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
