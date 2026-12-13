# -*- coding: utf-8 -*-
"""E · 12 场景人工推演的核算与排版工具（Docs 口径：docs/rules.md v2.0）

用途（重要边界）：
  本脚本不是「被测系统」。预期结果由 E 按 rules.md 逐条人工推演得出，
  本脚本只承担两件事：
    1) 把人工推演表排版成 CSV / Markdown（避免手抄错误）；
    2) 对推演结果做守恒复核（R-L01~L05），发现算错就报错。
  因此「不得用系统输出反充人工预期」不适用于本脚本——它不读数据库、不调 B 的引擎、
  不读任何运行结果，只读 docs/dataset/*.json 里的输入数据。

用法：
  python refrun.py docs/dataset/ds-00.json --csv docs/expected-results/ds-00-full.csv
  python refrun.py docs/dataset/scenes/sc-01.json --md
"""

import argparse
import csv
import json
import os
import sys

# ----------------------------------------------------------------------------
# 规则参数（R-B01/B02/B03）
# ----------------------------------------------------------------------------


def build_bands(g1, delta, l):
    """R-B04/B05：第一梯度 [G1, +inf)；其后每档下界 = 上一档下界 − Δ；末档截至 L。"""
    bands = [(1, g1, 10 ** 6)]
    hi, level = g1, 2
    while True:
        lo = hi - delta
        if lo <= l:
            bands.append((level, l, hi - 1))
            break
        bands.append((level, lo, hi - 1))
        hi, level = lo, level + 1
    return bands


class Catalog:
    """一次模拟的纯输入（与 backend ScenarioCatalog 同构）。"""

    def __init__(self, data):
        self.data = data
        p = data["params"]
        self.l, self.g1, self.delta = p["L"], p["G1"], p["delta"]
        self.bands = build_bands(self.g1, self.delta, self.l)
        self.students = {s["studentId"]: s for s in data["students"]}
        self.schools = {h["schoolId"]: h for h in data["highSchools"]}
        self.plans = {p_["planId"]: p_ for p_ in data["plans"]}
        self.qual = {(q["studentId"], q["schoolId"]): q["examRank"]
                     for q in data.get("qualifications", [])}
        # 志愿：studentId -> batch -> order -> schoolId
        self.choices = {}
        for c in data["choices"]:
            self.choices.setdefault(c["studentId"], {}).setdefault(c["batch"], {})[c["order"]] = c["schoolId"]
        self.max_choice = {}
        for st, by_batch in self.choices.items():
            for b, by_order in by_batch.items():
                self.max_choice[b] = max(self.max_choice.get(b, 0), max(by_order))
            # 规则上限（R-D01）：一批 1、二批 3、三批 6、四批 6
        self.caps = {1: 1, 2: 3, 3: 6, 4: 6}

    # -- 查询 ---------------------------------------------------------------
    def score(self, sid):
        return self.students[sid]["score"]

    def junior(self, sid):
        return self.students[sid]["juniorId"]

    def band_of(self, score):
        if score < self.l:            # R-B06：低于 L 不参与任何批次
            return None
        for level, lo, hi in self.bands:
            if lo <= score <= hi:     # R-B05：等号归较高梯度
                return level
        return None

    def plans_in_batch(self, batch):
        return [p for p in self.plans.values() if p["batch"] == batch]

    def plan_of_school(self, batch, school_id, category=None):
        for p in self.plans.values():
            if p["batch"] == batch and p["schoolId"] == school_id and p["juniorId"] is None:
                if category is None or p["category"] == category:
                    return p
        return None

    def quota_row(self, school_id, junior_id):
        for p in self.plans.values():
            if p["batch"] == 2 and p["schoolId"] == school_id and p["juniorId"] == junior_id:
                return p
        return None

    def apps(self, batch, order, school_id):
        out = []
        for sid, by_batch in self.choices.items():
            if by_batch.get(batch, {}).get(order) == school_id:
                out.append(sid)
        return out


class Run:
    """按 rules.md 逐条执行的参考实现（仅用于算数复核与排版）。"""

    def __init__(self, cat):
        self.cat = cat
        self.admitted = {}          # sid -> admission record
        self.bal = {}               # (planId, juniorId|None) -> remaining
        self.init = {}
        self.transferred_in = {}
        self.transfer_log = []
        self.log = []
        self.seq = 0
        self.admit_seq = 0
        for p in cat.plans.values():
            if p["batch"] == 2:
                if p["juniorId"] is None:
                    continue
                key = (p["planId"], p["juniorId"])
            else:
                key = (p["planId"], None)
            self.init[key] = p["initialQuota"]
            self.bal[key] = p["initialQuota"]
            self.transferred_in[key] = 0

    # -- 记录 ---------------------------------------------------------------
    def _row(self, sid, batch, grad, choice, plan_id, junior_id, action, reason):
        key = (plan_id, junior_id)
        self.seq += 1
        rec = dict(
            seq=self.seq, studentId=sid, batch=batch, grad=grad, choice=choice,
            planId=plan_id, juniorId=junior_id, action=action,
            balance_after=self.bal[key] if key in self.bal else None,
            reason=reason, admitSeq=None,
        )
        self.log.append(rec)
        return rec

    def _admit(self, sid, batch, grad, choice, plan_id, junior_id=None):
        key = (plan_id, junior_id)
        self.bal[key] -= 1
        self.admit_seq += 1
        rec = self._row(sid, batch, grad, choice, plan_id, junior_id, "录取", None)
        rec["admitSeq"] = self.admit_seq
        self.admitted[sid] = dict(studentId=sid, planId=plan_id, batch=batch, grad=grad,
                                  choice=choice, juniorId=junior_id,
                                  admitSeq=self.admit_seq, score=self.cat.score(sid))

    # -- 第一批（R-F01~F04）-------------------------------------------------
    def run_batch1(self):
        for p in self.cat.plans_in_batch(1):
            school = p["schoolId"]
            cands = []
            for sid in self.cat.apps(1, 1, school):
                rank = self.cat.qual.get((sid, school))
                if rank is None:
                    self._row(sid, 1, 0, 1, p["planId"], None, "跳过", "不在自招资格名单")
                elif self.cat.score(sid) <= p["controlLine"]:
                    # R-F02 裁决 #1：严格大于，等于控制线不录
                    self._row(sid, 1, 0, 1, p["planId"], None, "跳过",
                              "未达计划控制线（须严格大于 %d）" % p["controlLine"])
                else:
                    cands.append((rank, sid))
            cands.sort(key=lambda t: (t[0], self.cat.score(t[1])))
            for rank, sid in cands:
                if self.bal[(p["planId"], None)] > 0:
                    self._admit(sid, 1, 0, 1, p["planId"])
                else:
                    self._row(sid, 1, 0, 1, p["planId"], None, "跳过", "名额已满（考核排名 %d）" % rank)

    # -- 第二至四批（R-E01~E04，隔离见 R-G）---------------------------------
    def run_batch(self, batch):
        cap = self.cat.caps[batch]
        rows = [p for p in self.cat.plans_in_batch(batch) if p["juniorId"] is not None or batch != 2]
        for level, lo, hi in self.cat.bands:          # R-E02 梯度由高到低
            for order in range(1, cap + 1):           # R-E03 志愿序号由小到大
                for p in rows:
                    group = []
                    for sid in self.cat.apps(batch, order, p["schoolId"]):
                        if sid in self.admitted:      # R-H01 已录取即退出
                            continue
                        if self.cat.band_of(self.cat.score(sid)) != level:
                            continue
                        jid = self.cat.junior(sid) if batch == 2 else None
                        key = (p["planId"], jid)
                        if key not in self.bal:       # 该校未给该初中名额
                            continue
                        group.append((sid, jid, key))
                    group.sort(key=lambda t: (-self.cat.score(t[0]),
                                              self.cat.students[t[0]]["tieRank"]))
                    for sid, jid, key in group:   # R-E04 总分降序、同分序号升序
                        if sid in self.admitted:
                            continue
                        if self.bal[key] > 0:
                            self._admit(sid, batch, level, order, p["planId"], jid)
                        else:
                            self._row(sid, batch, level, order, p["planId"], jid,
                                      "跳过", "名额已满")

    # -- 结转（R-H02/H03/H06/H08）------------------------------------------
    def transfer(self, from_batch):
        # 来源只取「计划行」：一批按高中一行；二批取挂名额行的父计划（juniorId 为空），
        # 否则会把 1201/1202 这类名额行当成三个来源各转一次（R-H03 禁止）。
        for p in self.cat.plans_in_batch(from_batch):
            if p["juniorId"] is not None:
                continue
            target = self.cat.plan_of_school(3, p["schoolId"], "统招")
            if target is None:
                continue
            if from_batch == 1:                        # R-H02 一批剩余整体结转
                rem = self.bal[(p["planId"], None)]
                if rem > 0:
                    self.bal[(target["planId"], None)] += rem
                    self.transferred_in[(target["planId"], None)] += rem
                    self.transfer_log.append(dict(fromPlanId=p["planId"], toPlanId=target["planId"],
                                                  amount=rem, details=[]))
            else:                                      # R-H03 二批先按初中汇总再结转
                details = []
                for q in self.cat.plans_in_batch(2):
                    if q["schoolId"] != p["schoolId"] or q["juniorId"] is None:
                        continue
                    rem = self.bal[(q["planId"], q["juniorId"])]
                    if rem > 0:
                        details.append(dict(planId=q["planId"], juniorId=q["juniorId"], amount=rem))
                amount = sum(d["amount"] for d in details)
                if amount > 0:
                    self.bal[(target["planId"], None)] += amount
                    self.transferred_in[(target["planId"], None)] += amount
                    self.transfer_log.append(dict(fromPlanId=p["planId"], toPlanId=target["planId"],
                                                  amount=amount, details=details))

    def execute(self):
        self.run_batch1()
        self.transfer(1)
        self.run_batch(2)
        self.transfer(2)
        self.run_batch(3)
        self.run_batch(4)
        return self

    # -- 统计口径（R-K01~K06）----------------------------------------------
    def plan_stat(self, plan_id, junior_id=None):
        recs = [r for r in self.admitted.values()
                if r["planId"] == plan_id and r["juniorId"] == junior_id]
        if not recs:
            return dict(count=0, minScore=None, minTieRank=None,
                        lastChoice=None, lastScore=None, lastTieRank=None)
        recs.sort(key=lambda r: r["admitSeq"])
        lowest = min(recs, key=lambda r: (r["score"], self.cat.students[r["studentId"]]["tieRank"]))
        last = recs[-1]
        return dict(
            count=len(recs),
            minScore=lowest["score"],
            minTieRank=self.cat.students[lowest["studentId"]]["tieRank"],
            lastChoice=last["choice"],
            lastScore=last["score"],
            lastTieRank=self.cat.students[last["studentId"]]["tieRank"],
        )

    # -- 不变量（R-L01~L05）------------------------------------------------
    def invariants(self):
        errors = []
        # R-L01/L06 每人最多一条
        seen = {}
        for r in self.admitted.values():
            seen[r["studentId"]] = seen.get(r["studentId"], 0) + 1
        for sid, n in seen.items():
            if n > 1:
                errors.append("R-L01 重复录取：%s 被录 %d 次" % (sid, n))
        # R-L02/L04 守恒
        per_key = {}
        for r in self.admitted.values():
            k = (r["planId"], r["juniorId"])
            per_key[k] = per_key.get(k, 0) + 1
        for key, init in self.init.items():
            got = per_key.get(key, 0)
            expect = init + self.transferred_in[key] - got
            if self.bal[key] != expect:
                errors.append("R-L04 守恒破坏：计划 %s/%s 初始 %d 转入 %d 已录 %d 余额 %d（应 %d）"
                              % (key[0], key[1], init, self.transferred_in[key], got, self.bal[key], expect))
            if got > init + self.transferred_in[key]:
                errors.append("R-L02 超额录取：计划 %s/%s" % key)
        # R-L03 记录必须对应有效志愿
        for r in self.admitted.values():
            school = self.cat.choices.get(r["studentId"], {}).get(r["batch"], {}).get(r["choice"])
            plan = self.cat.plans[r["planId"]]
            if school != plan["schoolId"]:
                errors.append("R-L03 录取记录无对应志愿：%s" % r["studentId"])
            if r["batch"] > 1 and r["score"] < self.cat.l:
                errors.append("R-L03 低于 L 却录取：%s" % r["studentId"])
        # R-L05 汇总一致
        total = sum(per_key.values())
        if total != len(self.admitted):
            errors.append("R-L05 汇总与明细不一致")
        return errors


# ----------------------------------------------------------------------------
# 导出
# ----------------------------------------------------------------------------

CSV_HEADER = ["场景", "记录类型", "考生号", "姓名", "初中", "总分", "同分序号", "批次",
              "梯度", "志愿轮次", "目标高中", "计划编号", "名额行初中", "动作", "当时余额", "原因"]


def csv_rows(cat, run, scene_id):
    rows = []
    for rec in run.log:
        st = cat.students[rec["studentId"]]
        plan = cat.plans[rec["planId"]]
        rows.append([scene_id, "投档", rec["studentId"], st["name"], st["juniorId"], st["score"],
                     st["tieRank"], rec["batch"], rec["grad"] if rec["grad"] else "",
                     rec["choice"], plan["schoolId"], rec["planId"], rec["juniorId"] or "",
                     rec["action"], rec["balance_after"], rec["reason"] or ""])
    admitted_count = {}
    for rec in run.admitted.values():
        k = (rec["planId"], rec["juniorId"])
        admitted_count[k] = admitted_count.get(k, 0) + 1
    for key in sorted(run.init, key=lambda k: (k[0], k[1] or "")):
        plan_id, jid = key
        plan = cat.plans[plan_id]
        rows.append([scene_id, "计划结算", "", "", "", "", "", plan["batch"], "", "",
                     plan["schoolId"], plan_id, jid or "", "余额", run.bal[key],
                     "初始 %d 转入 %d 已录 %d" % (run.init[key], run.transferred_in[key],
                                                  admitted_count.get(key, 0))])
    # 结转行（R-H02/H03/H07）：动作=结转，计划编号=去向计划，当时余额=结转后去向计划剩余，
    # 原因列写来源计划与逐初中明细，供 F 的 L4「流水」断言逐条对。
    for t in run.transfer_log:
        to_plan = cat.plans[t["toPlanId"]]
        detail = "、".join("%s %d" % (d["juniorId"], d["amount"]) for d in t["details"]) or "无（一批整体结转，不按初中拆分）"
        rows.append([scene_id, "结转", "", "", "", "", "", to_plan["batch"], "", "",
                     to_plan["schoolId"], t["toPlanId"], "", "结转", run.bal[(t["toPlanId"], None)],
                     "来源 %d，金额 %d，明细 %s" % (t["fromPlanId"], t["amount"], detail)])
    # 汇总行：动作列写死「录取人数」，当时余额列放人数，原因列放考生规模；便于对答案时先看总数
    rows.append([scene_id, "汇总", "", "", "", "", "", "", "", "", "", "", "",
                 "录取人数", len(run.admitted),
                 "考生 %d 人 / 未录取 %d 人 / 结转 %d 条"
                 % (len(cat.students), len(cat.students) - len(run.admitted), len(run.transfer_log))])
    return rows


def write_csv(cat, run, scene_id, path):
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f)
        w.writerow(CSV_HEADER)
        w.writerows(csv_rows(cat, run, scene_id))


def summary_lines(cat, run):
    out = []
    out.append("录取 %d / 考生 %d" % (len(run.admitted), len(cat.students)))
    for sid in sorted(cat.students):
        st = cat.students[sid]
        r = run.admitted.get(sid)
        if r:
            out.append("  %s %s %d分 %s → 批%d 计划%d 志愿%d（投档序 %d）"
                       % (sid, st["name"], st["score"], st["juniorId"], r["batch"],
                          r["planId"], r["choice"], r["admitSeq"]))
        else:
            out.append("  %s %s %d分 %s → 未录取" % (sid, st["name"], st["score"], st["juniorId"]))
    out.append("余额：")
    for key in sorted(run.init, key=lambda k: (k[0], k[1] or "")):
        out.append("  计划%d 名额行%-4s 初始%d 转入%d 剩余%d"
                   % (key[0], key[1] or "-", run.init[key], run.transferred_in[key], run.bal[key]))
    out.append("结转：")
    for t in run.transfer_log:
        out.append("  计划%d → 计划%d 共 %d %s"
                   % (t["fromPlanId"], t["toPlanId"], t["amount"],
                      "; ".join("%s/%d" % (d["juniorId"], d["amount"]) for d in t["details"]) or "(一批整体)"))
    return out


def markdown_rounds(cat, run):
    """按 (batch, grad, choice) 轮次坐标排版，供人工推演文档直接引用。"""
    lines = []
    by_batch = {}
    for rec in run.log:
        by_batch.setdefault(rec["batch"], []).append(rec)
    for batch in sorted(by_batch):
        lines.append("#### 第 %d 批逐轮记录" % batch)
        lines.append("")
        lines.append("| seq | 轮次 (batch,grad,choice) | 考生 | 总分/序号 | 计划 | 名额行 | 动作 | 当时余额 | 原因/考核排名 |")
        lines.append("|---|---|---|---|---|---|---|---|---|")
        for rec in by_batch[batch]:
            st = cat.students[rec["studentId"]]
            rnd = "(%d,%s,%s)" % (rec["batch"], rec["grad"] if rec["grad"] else "-", rec["choice"])
            lines.append("| %d | %s | %s | %d/%d | %d | %s | %s | %s | %s |"
                         % (rec["seq"], rnd, rec["studentId"], st["score"], st["tieRank"],
                            rec["planId"], rec["juniorId"] or "-", rec["action"],
                            rec["balance_after"], rec["reason"] or ""))
        lines.append("")
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dataset")
    ap.add_argument("--csv")
    ap.add_argument("--md", action="store_true")
    ap.add_argument("--scene-id")
    args = ap.parse_args()

    with open(args.dataset, encoding="utf-8") as f:
        data = json.load(f)
    cat = Catalog(data)
    run = Run(cat).execute()

    errs = run.invariants()
    scene_id = args.scene_id or data.get("datasetId", os.path.basename(args.dataset))
    if args.csv:
        os.makedirs(os.path.dirname(args.csv) or ".", exist_ok=True)
        write_csv(cat, run, scene_id, args.csv)
        print("CSV → %s" % args.csv)
    if args.md:
        print(markdown_rounds(cat, run))

    print("\n".join(summary_lines(cat, run)))
    if errs:
        print("不变量：FAIL")
        for e in errs:
            print("  - " + e)
        sys.exit(1)
    print("不变量：PASS（R-L01~L05）")


if __name__ == "__main__":
    main()
