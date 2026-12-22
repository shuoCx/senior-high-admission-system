#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""中考招生投档引擎的 Python 参考实现（独立于后端 Java 引擎）。

用途：给「现场演示数据集」挑 B 套对照方案 —— 在不写库的前提下，
推演 A 套（基线）与任意「只改一条志愿」的变体的投档结果，输出两次结果的差异。

它按 `backend/src/main/java/com/gzhu/admission/engine/` 下三个类的口径逐行复刻：
  - AdmissionEngine#execute：余额初始化 + 批次轮转 + 两次结转
  - BatchRoundRunner：第一批按考核排名录取（不走梯度）、结转①（一→三）、结转②（二→三）
  - LadderEngine：梯度从高到低（外层）× 志愿序号从小到大（中层），
                  同一轮次内按「总分降序 → 同分序号升序」录取；二批按「高中×初中」名额行隔离
  - AdmitOrSkip：余额 > 0 录取，否则写「名额已满」跳过

数据来源：只读查询演示小库 admission_db（脚本内全部为 SELECT，绝不写库）。
用法：
    python scripts/simulate-engine.py                    # 打印基线结果
    python scripts/simulate-engine.py --scan             # 枚举所有合法的单条志愿改动并比较差异
    python scripts/simulate-engine.py --variant 6:2:2:H001   # 考生6 第2批 第2志愿 改为 H001
"""

import argparse
import subprocess
import sys
from collections import OrderedDict

MYSQL = r"D:\development\mysql-8.0.34-winx64\bin\mysql.exe"
DB = "admission_db"
G1, DELTA, L = 712, 40, 492


# ---------------------------------------------------------------- 数据库读取
def query(sql):
    """只读 SELECT：调用 mysql 客户端，输出 TSV。"""
    args = [MYSQL, "-uroot", "-p1234", "--default-character-set=utf8mb4",
            "--batch", "--raw", DB, "-e", sql]
    proc = subprocess.run(args, capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError("mysql 失败：" + proc.stderr.decode("utf-8", "replace"))
    text = proc.stdout.decode("utf-8", "replace").replace("\r\n", "\n").replace("\r", "\n")
    lines = [ln for ln in text.split("\n") if ln.strip() != ""]
    if not lines:
        return []
    header = lines[0].split("\t")
    rows = []
    for ln in lines[1:]:
        cells = ln.split("\t")
        row = OrderedDict()
        for i, h in enumerate(header):
            v = cells[i] if i < len(cells) else ""
            row[h] = None if v == "NULL" else v
        rows.append(row)
    return rows


def load_catalog():
    cat = {}
    cat["students"] = [
        {"student_id": int(r["student_id"]), "name": r["name"], "junior_id": r["junior_id"],
         "total_score": int(r["total_score"]), "tie_rank": int(r["tie_rank"])}
        for r in query("SELECT * FROM student ORDER BY student_id")
    ]
    cat["high_schools"] = [
        {"school_id": r["school_id"], "name": r["name"], "grade_type": int(r["grade_type"]),
         "recruit_batch": int(r["recruit_batch"]), "year": int(r["year"])}
        for r in query("SELECT * FROM high_school ORDER BY school_id")
    ]
    cat["junior_schools"] = [
        {"school_id": r["school_id"], "name": r["name"], "year": int(r["year"])}
        for r in query("SELECT * FROM junior_school ORDER BY school_id")
    ]
    cat["plans"] = [
        {"plan_id": int(r["plan_id"]), "high_school_id": r["high_school_id"], "batch": int(r["batch"]),
         "category": int(r["category"]), "initial_quota": int(r["initial_quota"]),
         "control_line": None if r["control_line"] is None else int(r["control_line"])}
        for r in query("SELECT * FROM admission_plan ORDER BY plan_id")
    ]
    cat["quotas"] = [
        {"plan_id": int(r["plan_id"]), "junior_id": r["junior_id"],
         "allocated_quota": int(r["allocated_quota"])}
        for r in query("SELECT * FROM quota_allocation ORDER BY plan_id, id")
    ]
    cat["choices"] = [
        {"student_id": int(r["student_id"]), "batch": int(r["batch"]),
         "choice_order": int(r["choice_order"]), "target_school_id": r["target_school_id"]}
        for r in query("SELECT * FROM application ORDER BY student_id, batch, choice_order")
    ]
    cat["qualifications"] = [
        {"student_id": int(r["student_id"]), "high_school_id": r["high_school_id"],
         "qualified": int(r["qualified"]), "exam_rank": int(r["exam_rank"])}
        for r in query("SELECT * FROM admission_qualification ORDER BY id")
    ]
    return cat


# ---------------------------------------------------------------- 引擎复刻
def grad_of(score, g1=G1, delta=DELTA, min_line=L):
    if score < min_line:
        return -1
    if score >= g1:
        return 1
    level, hi = 2, g1
    while True:
        lo = hi - delta
        if lo <= min_line:
            return level
        if score >= lo:
            return level
        hi, level = lo, level + 1


def gradient_count(g1=G1, delta=DELTA, min_line=L):
    count, hi = 1, g1
    while True:
        lo = hi - delta
        if lo <= min_line:
            return count + 1
        hi, count = lo, count + 1


def simulate(cat, g1=G1, delta=DELTA, min_line=L):
    students = {s["student_id"]: s for s in cat["students"]}
    plans = cat["plans"]
    quotas_by_plan = {}
    for q in cat["quotas"]:
        quotas_by_plan.setdefault(q["plan_id"], []).append(q)
    choices = cat["choices"]
    admitted = set()
    balances = {}
    logs = []

    def key(pid, junior):
        return "%s#%s" % (pid, "null" if junior is None else junior)

    # 余额初始化（R-J01）
    for p in plans:
        if p["batch"] == 2 and quotas_by_plan.get(p["plan_id"]):
            for qa in quotas_by_plan[p["plan_id"]]:
                balances[key(p["plan_id"], qa["junior_id"])] = qa["allocated_quota"]
        else:
            balances[key(p["plan_id"], None)] = p["initial_quota"]

    def try_admit(s, pid, junior, batch, order):
        k = key(pid, junior)
        remain = balances.get(k, 0)
        if remain <= 0:
            logs.append({"student_id": s["student_id"], "batch": batch, "order": order,
                         "school": None, "plan": pid, "kind": "skip", "reason": "名额已满"})
            return False
        balances[k] = remain - 1
        admitted.add(s["student_id"])
        logs.append({"student_id": s["student_id"], "batch": batch, "order": order,
                     "school": None, "plan": pid, "kind": "admit", "reason": ""})
        return True

    # ---- 第一批：自主招生，按校内核内考核排名录取（R-F01~R-F04）
    qual = {}
    for q in cat["qualifications"]:
        if q["qualified"] is None or q["qualified"] == 1:
            qual["%s#%s" % (q["student_id"], q["high_school_id"])] = q
    for p in plans:
        if p["batch"] != 1:
            continue
        cands = []
        for c in choices:
            if c["batch"] != 1 or c["choice_order"] != 1:
                continue
            if c["target_school_id"] != p["high_school_id"]:
                continue
            if c["student_id"] in admitted:
                continue
            s = students.get(c["student_id"])
            if s is None:
                continue
            q = qual.get("%s#%s" % (s["student_id"], p["high_school_id"]))
            if q is None:
                logs.append({"student_id": s["student_id"], "batch": 1, "order": 1,
                             "school": p["high_school_id"], "plan": p["plan_id"],
                             "kind": "skip", "reason": "不在自招资格名单"})
                continue
            if p["control_line"] is not None and s["total_score"] <= p["control_line"]:
                logs.append({"student_id": s["student_id"], "batch": 1, "order": 1,
                             "school": p["high_school_id"], "plan": p["plan_id"],
                             "kind": "skip", "reason": "未达计划控制线"})
                continue
            cands.append((s, q))
        cands.sort(key=lambda x: (x[1]["exam_rank"] if x[1]["exam_rank"] is not None else 10 ** 9,
                                  -x[0]["total_score"]))
        for s, _q in cands:
            if s["student_id"] in admitted:
                continue
            try_admit(s, p["plan_id"], None, 1, 1)

    # ---- 结转①：一批剩余名额并入本校三批统招（R-H02）
    for p in plans:
        if p["batch"] != 1:
            continue
        to = next((q for q in plans if q["batch"] == 3 and q["high_school_id"] == p["high_school_id"]), None)
        if to is None:
            continue
        remain = balances.get(key(p["plan_id"], None), 0)
        if remain <= 0:
            continue
        balances[key(to["plan_id"], None)] = balances.get(key(to["plan_id"], None), 0) + remain
        balances[key(p["plan_id"], None)] = 0

    def ladder(batch, max_choices, isolated):
        rows = []
        for p in plans:
            if p["batch"] != batch:
                continue
            if batch == 2:
                if not quotas_by_plan.get(p["plan_id"]):
                    continue
                for qa in quotas_by_plan[p["plan_id"]]:
                    rows.append((p, p["plan_id"], p["high_school_id"], qa["junior_id"]))
            else:
                rows.append((p, p["plan_id"], p["high_school_id"], None))
        rows.sort(key=lambda r: r[1])
        max_grad = gradient_count(g1, delta, min_line)
        for grad in range(1, max_grad + 1):
            for order in range(1, max_choices + 1):
                by_school = {}
                for c in choices:
                    if c["batch"] != batch or c["choice_order"] != order:
                        continue
                    by_school.setdefault(c["target_school_id"], []).append(c)
                for (p, row_pid, school, junior) in rows:
                    pool = by_school.get(school)
                    if not pool:
                        continue
                    cands = []
                    for c in pool:
                        if c["student_id"] in admitted:
                            continue
                        s = students.get(c["student_id"])
                        if s is None or s["total_score"] < min_line:
                            continue
                        if grad_of(s["total_score"], g1, delta, min_line) != grad:
                            continue
                        if isolated:
                            if junior != s["junior_id"]:
                                continue
                            if key(row_pid, junior) not in balances:
                                continue
                        cands.append(s)
                    cands.sort(key=lambda s: (-s["total_score"], s["tie_rank"]))
                    for s in cands:
                        if s["student_id"] in admitted:
                            continue
                        if try_admit(s, row_pid, junior, batch, order):
                            logs[-1]["school"] = school

    # ---- 第二批：名额分配（按「高中×初中」名额行隔离）
    ladder(2, 3, True)

    # ---- 结转②：二批剩余名额并入本校三批统招（R-H03）
    for p in plans:
        if p["batch"] != 2 or not quotas_by_plan.get(p["plan_id"]):
            continue
        to = next((q for q in plans if q["batch"] == 3 and q["high_school_id"] == p["high_school_id"]), None)
        if to is None:
            continue
        total = 0
        for qa in quotas_by_plan[p["plan_id"]]:
            remain = balances.get(key(p["plan_id"], qa["junior_id"]), 0)
            if remain > 0:
                total += remain
                balances[key(p["plan_id"], qa["junior_id"])] = 0
        if total <= 0:
            continue
        balances[key(to["plan_id"], None)] = balances.get(key(to["plan_id"], None), 0) + total

    # ---- 第三、四批：统招
    ladder(3, 6, False)
    ladder(4, 6, False)

    results = {}
    for s in cat["students"]:
        hit = next((l for l in logs if l["kind"] == "admit" and l["student_id"] == s["student_id"]), None)
        results[s["student_id"]] = None if hit is None else (hit["batch"], hit["order"], hit["school"])
    return results, logs, balances


# ---------------------------------------------------------------- 命令行
def fmt(res, cat):
    names = {s["student_id"]: s["name"] for s in cat["students"]}
    out = []
    for sid in sorted(res):
        r = res[sid]
        out.append("%2d %-5s %-8s %s" % (sid, names[sid], cat["students"][sid - 1]["total_score"],
                                          "未录取" if r is None else "第%d批 第%d志愿 %s" % r))
    return "\n".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--scan", action="store_true", help="枚举所有合法的单条志愿改动")
    ap.add_argument("--variant", help="考生:批次:志愿序号:目标高中")
    args = ap.parse_args()

    cat = load_catalog()
    base, _, _ = simulate(cat)
    print("== 基线 A 套投档结果（L=%d G1=%d Δ=%d）==" % (L, G1, DELTA))
    print(fmt(base, cat))

    if args.variant:
        sid, batch, order, school = [int(x) for x in args.variant.split(":")[0:3]] + [args.variant.split(":")[3]]
        var = {"students": list(cat["students"]), "plans": list(cat["plans"]),
               "quotas": list(cat["quotas"]), "qualifications": list(cat["qualifications"]),
               "choices": []}
        for c in cat["choices"]:
            if c["student_id"] == sid and c["batch"] == batch and c["choice_order"] == order:
                c = dict(c)
                c["target_school_id"] = school
            var["choices"].append(c)
        res, _, _ = simulate(var)
        print("\n== 变体结果 ==")
        print(fmt(res, cat))
        print("\n== 差异 ==")
        for s in sorted(base):
            if base[s] != res[s]:
                print("考生 %d：%s → %s" % (s, base[s], res[s]))

    if args.scan:
        print("\n== 枚举所有合法单条志愿改动 ==")
        schools_by_batch = {}
        for p in cat["plans"]:
            schools_by_batch.setdefault(p["batch"], set()).add(p["high_school_id"])
        used = {}
        for c in cat["choices"]:
            used.setdefault((c["student_id"], c["batch"]), set()).add(c["target_school_id"])
        for c in cat["choices"]:
            for school in sorted(schools_by_batch.get(c["batch"], set())):
                if school == c["target_school_id"]:
                    continue
                if school in used[(c["student_id"], c["batch"])]:
                    continue
                var = {"students": list(cat["students"]), "plans": list(cat["plans"]),
                       "quotas": list(cat["quotas"]), "qualifications": list(cat["qualifications"]),
                       "choices": []}
                for x in cat["choices"]:
                    if x is c:
                        x = dict(x)
                        x["target_school_id"] = school
                    var["choices"].append(x)
                res, _, _ = simulate(var)
                diff = [(s, base[s], res[s]) for s in sorted(base) if base[s] != res[s]]
                score = cat["students"][c["student_id"] - 1]["total_score"]
                print("考生%2d(%3d分) 第%d批第%d志愿 %s→%s : 差异 %d 人 %s" % (
                    c["student_id"], score, c["batch"], c["choice_order"], c["target_school_id"],
                    school, len(diff), diff))


if __name__ == "__main__":
    main()
