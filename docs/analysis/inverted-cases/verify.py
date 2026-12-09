# -*- coding: utf-8 -*-
"""Issue #31 倒挂组合数据集的核算入口：重算并打印分组统计，与 expected.json 比对。

用法：python inverted-cases/verify.py
"""
import json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from refsim import Sim

LAB = {2010: "H201 一批", 2011: "H201 二批", 2012: "H201 三批",
       2020: "H202 一批", 2021: "H202 二批", 2022: "H202 三批",
       2030: "H203 一批", 2031: "H203 二批", 2032: "H203 三批"}

def main():
    data = json.load(open(os.path.join(HERE, "data.json"), encoding="utf-8"))
    sim = Sim(data).run()
    res = sim.result()

    print("参数：G1=%s Δ=%s L=%s ｜ 考生 %d 人" % (
        data["meta"]["params"]["g1"], data["meta"]["params"]["delta"],
        data["meta"]["params"]["l"], len(data["students"])))
    print("录取 %d 人，未录取 %s\n" % (len(res["admissions"]),
                                     [u["name"] for u in res["unadmitted"]]))

    stats = {}
    for pid in sorted(LAB):
        rows = [a for a in res["admissions"] if a["plan_id"] == pid]
        if not rows:
            stats[pid] = None
            print("%-9s 无人录取" % LAB[pid])
            continue
        rows.sort(key=lambda x: x["admit_seq"])
        n = len(rows)
        mn = min(r["score"] for r in rows)
        avg = round(sum(r["score"] for r in rows) / n, 1)
        stats[pid] = dict(n=n, minScore=mn, avg=avg, last=rows[-1]["score"])
        print("%-9s n=%d min=%3d avg=%6.1f 末位=%3d（%s，志愿%d）" % (
            LAB[pid], n, mn, avg, rows[-1]["score"], rows[-1]["name"], rows[-1]["choice_order"]))

    print("\n批次对倒挂（gap = 前批 min − 后批 min）：")
    for hid, f, fb, b, bb in [("H201", 2011, 2, 2012, 3), ("H202", 2021, 2, 2022, 3),
                              ("H203", 2030, 1, 2031, 2)]:
        if stats[f] and stats[b]:
            gap = stats[f]["minScore"] - stats[b]["minScore"]
            print("  %s %d→%d  front=%d back=%d  gap=%+d  avgGap=%+.1f  %s" % (
                hid, fb, bb, stats[f]["minScore"], stats[b]["minScore"], gap,
                stats[f]["avg"] - stats[b]["avg"],
                "后批反超" if gap < 0 else ("前批倒挂" if gap > 0 else "持平")))

    exp_path = os.path.join(HERE, "expected.json")
    if os.path.exists(exp_path):
        exp = json.load(open(exp_path, encoding="utf-8"))
        ok = True
        for c in exp["combos"]:
            pid_f = {1: 2010, 2: 2011, 3: 2012, 4: 0}[c["frontBatch"]]
            # 组合按学校取对应批次计划
            m = {"H201": (2011, 2012), "H202": (2021, 2022), "H203": (2030, 2031)}[c["schoolId"]]
            f = stats[m[0]]
            b = stats[m[1]]
            if not f or not b:
                ok = False
                print("  ✗ %s 缺数据" % c["schoolId"])
                continue
            if f["minScore"] != c["frontMin"] or b["minScore"] != c["backMin"]:
                ok = False
                print("  ✗ %s 与 expected 不一致" % c["schoolId"])
            else:
                print("  ✓ %s 与 expected 一致（gap=%+d）" % (c["schoolId"], c["frontMin"] - c["backMin"]))
        print("结论：", "通过" if ok else "不通过")
        return 0 if ok else 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
