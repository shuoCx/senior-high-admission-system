# -*- coding: utf-8 -*-
"""滑档案例核算器入口：对 data/*.json 复算，并与 expected/run-*.json 对答案。

用法：
    python tools/verify_run.py data/baseline.json expected/run-baseline.json
    python tools/verify_run.py data/variant-a1.json
"""
import json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from refsim import Sim


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def key_of(rec):
    return (rec["student_id"], rec["batch"], rec["plan_id"], rec["choice_order"])


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    data = load(sys.argv[1])
    exp = load(sys.argv[2]) if len(sys.argv) > 2 else None

    sim = Sim(data).run()
    res = sim.result()
    print("数据：%s" % sys.argv[1])
    print("参数：G1=%s Δ=%s L=%s" % (data["meta"]["params"]["g1"],
                                    data["meta"]["params"]["delta"],
                                    data["meta"]["params"]["l"]))
    print("录取 %d 人，未录取 %d 人" % (len(res["admissions"]), len(res["unadmitted"])))
    for u in res["unadmitted"]:
        print("  未录取：%s（%d 分）" % (u["name"], u["score"]))

    ok = True
    if exp:
        got = {key_of(a) for a in res["admissions"]}
        want = {(a["studentId"], a["batch"], a["planId"], a["choiceOrder"]) for a in exp["admissionOrder"]}
        if got != want:
            ok = False
            print("  ✗ 录取集合不一致")
            for x in sorted(got - want):
                print("    多出：", x)
            for x in sorted(want - got):
                print("    缺失：", x)
        else:
            print("  ✓ 录取集合与预期一致（%d 条）" % len(want))

        gb = {(b["plan_id"], b["junior_id"]): b["remaining"] for b in res["balances"]}
        wb = {(b["plan_id"], b["junior_id"]): b["remaining"] for b in exp["balances"]}
        if gb != wb:
            ok = False
            print("  ✗ 余额不一致：", [(k, gb.get(k), wb.get(k)) for k in set(gb) | set(wb) if gb.get(k) != wb.get(k)])
        else:
            print("  ✓ 计划余额一致（%d 行）" % len(wb))

    print("结论：", "通过" if ok else "不通过")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
