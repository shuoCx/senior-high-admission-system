# -*- coding: utf-8 -*-
"""独立参考核算器（H · 滑档案例推演用）
严格按 docs/rules.md v2.0 实现，不依赖 B 的引擎，用于核算逐轮余额与预期名单。
"""
import json, collections

L = 492
G1 = 712
DELTA = 40

def bands(g1=G1, delta=DELTA, l=L):
    """第一梯度 总分≥G1；第二梯度 G1-Δ≤总分<G1；……末档截至 L（含 L）。R-B03/B04"""
    out = [(1, g1, 10 ** 6)]
    hi = g1
    level = 2
    while True:
        lo = hi - delta
        if lo <= l:
            out.append((level, l, hi - 1))
            break
        out.append((level, lo, hi - 1))
        hi = lo
        level += 1
    return out

def band_of(score, bd):
    if score < L:
        return None
    for level, lo, hi in bd:
        if lo <= score <= hi:
            return level
    return None

class Sim:
    def __init__(self, data):
        self.d = data
        self.B = bands()
        self.admitted = {}          # student_id -> record
        self.balance = {}           # (plan_id, junior_id or None) -> remaining
        self.initial = {}
        self.transferred = collections.Counter()
        self.log = []               # 逐轮日志
        self.seq = 0
        self.admit_seq = 0
        self.transfer_log = []
        self._init_balances()

    def _init_balances(self):
        for p in self.d["plans"]:
            if p["batch"] == 2:
                for q in self.d["quota_allocations"]:
                    if q["plan_id"] == p["plan_id"]:
                        self.initial[(p["plan_id"], q["junior_id"])] = q["allocated_quota"]
                        self.balance[(p["plan_id"], q["junior_id"])] = q["allocated_quota"]
            else:
                self.initial[(p["plan_id"], None)] = p["initial_quota"]
                self.balance[(p["plan_id"], None)] = p["initial_quota"]

    def apps(self, batch, school_id):
        return [a for a in self.d["applications"]
                if a["batch"] == batch and a["target_school_id"] == school_id]

    def plan_of(self, batch, school_id, category=None):
        for p in self.d["plans"]:
            if p["batch"] == batch and p["high_school_id"] == school_id:
                if category is None or p["category"] == category:
                    return p
        return None

    # ---------- 第一批 R-F01~F04 ----------
    def run_batch1(self):
        for p in [p for p in self.d["plans"] if p["batch"] == 1]:
            sid = p["high_school_id"]
            key = (p["plan_id"], None)
            cands = []
            for a in self.apps(1, sid):
                st = self.stu(a["student_id"])
                q = self.qual(a["student_id"], sid)
                if q is None or not q["qualified"]:
                    continue
                cands.append((q["exam_rank"], a, st))
            cands.sort(key=lambda t: t[0])
            for rank, a, st in cands:
                if st["total_score"] <= p["control_line"]:      # R-F02 严格大于
                    self._skip(1, 0, 0, p, a["student_id"], "低于控制线", self.balance[key], None)
                    continue
                if self.balance[key] <= 0:
                    self._skip(1, 0, 0, p, a["student_id"], "名额已满", self.balance[key], None)
                    continue
                self._admit(1, 0, 0, p, a["student_id"], a["choice_order"])

    # ---------- 第二至四批：梯度 → 志愿轮次 → 排序 ----------
    def run_batch(self, batch, rounds):
        plans = [p for p in self.d["plans"] if p["batch"] == batch]
        for level, lo, hi in self.B:
            for rnd in range(1, rounds + 1):
                # 本轮每个计划各自的候选组
                for p in plans:
                    cands = []
                    for a in self.apps(batch, p["high_school_id"]):
                        if a["choice_order"] != rnd:
                            continue
                        st = self.stu(a["student_id"])
                        if a["student_id"] in self.admitted:
                            continue
                        if st["total_score"] < L:                # R-B06
                            continue
                        if band_of(st["total_score"], self.B) != level:   # R-B05 归较高梯度
                            continue
                        if p["control_line"] is not None and st["total_score"] < p["control_line"]:
                            continue
                        jid = st["junior_id"] if batch == 2 else None
                        key = (p["plan_id"], jid)
                        if self.balance[key] <= 0:
                            self._skip(batch, level, rnd, p, a["student_id"],
                                       "名额已满", self.balance[key], None, jid)
                            continue
                        cands.append((st, a, jid, key))
                    cands.sort(key=lambda t: (-t[0]["total_score"], t[0]["tie_rank"]))
                    for st, a, jid, key in cands:
                        if st["student_id"] in self.admitted:
                            continue
                        if self.balance[key] <= 0:
                            self._skip(batch, level, rnd, p, st["student_id"],
                                       "名额已满", self.balance[key], None, jid)
                            continue
                        self._admit(batch, level, rnd, p, st["student_id"], a["choice_order"], jid)

    def _admit(self, batch, level, rnd, p, sid, choice, jid=None):
        key = (p["plan_id"], jid)
        self.admit_seq += 1
        self.balance[key] -= 1
        self.admitted[sid] = dict(student_id=sid, plan_id=p["plan_id"], batch=batch,
                                  choice_order=choice, admit_seq=self.admit_seq,
                                  grad_level=level, choice_round=rnd, balance_after=self.balance[key],
                                  junior_id=jid)
        self.seq += 1
        self.log.append(dict(seq=self.seq, batch=batch, grad_level=level, choice_round=rnd,
                             plan_id=p["plan_id"], junior_id=jid, student_id=sid,
                             action=1, reason=None, balance_after=self.balance[key],
                             score=self.stu(sid)["total_score"]))

    def _skip(self, batch, level, rnd, p, sid, reason, bal, last, jid=None):
        self.seq += 1
        self.log.append(dict(seq=self.seq, batch=batch, grad_level=level, choice_round=rnd,
                             plan_id=p["plan_id"], junior_id=jid, student_id=sid,
                             action=2, reason=reason, balance_after=bal,
                             score=self.stu(sid)["total_score"]))

    # ---------- 结转 R-H02/H03 ----------
    def transfer_b1(self):
        for p in [p for p in self.d["plans"] if p["batch"] == 1]:
            rem = self.balance[(p["plan_id"], None)]
            target = self.plan_of(3, p["high_school_id"], 3)
            if rem > 0 and target:
                self.balance[(target["plan_id"], None)] += rem
                self.transferred[target["plan_id"]] += rem
                self.transfer_log.append(dict(from_plan_id=p["plan_id"], to_plan_id=target["plan_id"],
                                              amount=rem, details=[]))

    def transfer_b2(self):
        for p in [p for p in self.d["plans"] if p["batch"] == 2]:
            details = []
            for q in self.d["quota_allocations"]:
                if q["plan_id"] != p["plan_id"]:
                    continue
                rem = self.balance[(p["plan_id"], q["junior_id"])]
                if rem > 0:
                    details.append(dict(junior_id=q["junior_id"], amount=rem))
            amount = sum(x["amount"] for x in details)
            target = self.plan_of(3, p["high_school_id"], 3)
            if amount > 0 and target:
                self.balance[(target["plan_id"], None)] += amount
                self.transferred[target["plan_id"]] += amount
                self.transfer_log.append(dict(from_plan_id=p["plan_id"], to_plan_id=target["plan_id"],
                                              amount=amount, details=details))

    def stu(self, sid):
        return next(s for s in self.d["students"] if s["student_id"] == sid)

    def qual(self, sid, hid):
        for q in self.d.get("qualifications", []):
            if q["student_id"] == sid and q["high_school_id"] == hid:
                return q
        return None

    def run(self):
        self.run_batch1()
        self.transfer_b1()
        self.run_batch(2, 3)
        self.transfer_b2()
        self.run_batch(3, 6)
        self.run_batch(4, 6)
        return self

    # ---------- 输出 ----------
    def result(self):
        out = dict(admissions=[], balances=[], transfers=self.transfer_log,
                   unadmitted=[])
        for sid, r in self.admitted.items():
            st = self.stu(sid)
            rec = {k: v for k, v in r.items() if k != "student_id"}
            rec["student_junior_id"] = st["junior_id"]
            out["admissions"].append(dict(student_id=sid, name=st["name"],
                                          score=st["total_score"],
                                          tie_rank=st["tie_rank"], **rec))
        out["admissions"].sort(key=lambda x: x["admit_seq"])
        for (pid, jid), rem in sorted(self.balance.items(), key=lambda t: (t[0][0], t[0][1] or "")):
            out["balances"].append(dict(plan_id=pid, junior_id=jid,
                                        initial_quota=self.initial[(pid, jid)],
                                        transferred_in=self.transferred[pid] if jid is None else 0,
                                        remaining=rem))
        for s in self.d["students"]:
            if s["student_id"] not in self.admitted:
                out["unadmitted"].append(dict(student_id=s["student_id"], name=s["name"],
                                              score=s["total_score"], junior_id=s["junior_id"]))
        return out

    def trace(self, sid):
        return [l for l in self.log if l["student_id"] == sid]
