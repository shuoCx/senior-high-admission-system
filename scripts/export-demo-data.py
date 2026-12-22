#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""从演示小库 admission_db（只读）导出「现场演示用 Excel 数据集」三组文件。

    docs/demo-data/A/     基线套（= 当前 admission_db 的全量数据）
    docs/demo-data/B/     对照套（= A 套逐字节相同，仅 choices.xlsx 改了 1 条志愿）
    docs/demo-data/bad/   坏文件（用于演示导入校验与错误明细）
    docs/demo-data/optional/  可选进阶变体（批次滑档，演示时按需选用）

硬性约束：
  * 本脚本对 admission_db **只做 SELECT**，不执行任何写操作。
  * 导入格式以 backend/src/main/java/com/gzhu/admission/service/importer/ExcelImportService.java 为准：
      - 只读 Excel 第 1 个 sheet（sheet 名统一 data）；
      - 带 quota 工作表时，第 1 个 sheet 必须只有 1 行计划且 batch=2（validateQuotaBinding:641）；
      - 表头顺序固定，见 HEADERS（ExcelImportService.java:103-108）。

用法：
    python scripts/export-demo-data.py          # 导出 + 自检
    python scripts/export-demo-data.py --check  # 只自检已有文件
"""

import argparse
import shutil
import subprocess
import sys
from pathlib import Path

from openpyxl import Workbook, load_workbook

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")

PROJECT = Path(__file__).resolve().parents[1]
OUT_DIR = PROJECT / "docs" / "demo-data"
MYSQL = r"D:\development\mysql-8.0.34-winx64\bin\mysql.exe"
DB = "admission_db"

# ---------------------------------------------------------------- 导入格式常量
HEADERS = {
    "schools-high": ["school_id", "name", "grade_type", "recruit_batch", "year"],
    "schools-junior": ["school_id", "name", "year"],
    "students": ["student_id", "name", "junior_id", "total_score", "tie_rank"],
    "plans": ["high_school_id", "batch", "category", "initial_quota", "control_line"],
    "qualifications": ["student_id", "high_school_id", "qualified", "exam_rank"],
    "choices": ["student_id", "batch", "choice_order", "target_school_id"],
}
QUOTA_HEADER = ["junior_id", "allocated_quota"]

# 批次 -> 志愿序号上限（R-D01，ExcelImportService.CHOICE_LIMIT）
CHOICE_LIMIT = {1: 1, 2: 3, 3: 6, 4: 6}

# B 套相对 A 套唯一的一处改动：考生 8 姚轩静（655 分）第三批第 1 志愿 H001 -> H002
B_VARIANT = {"student_id": 8, "batch": 3, "choice_order": 1, "old": "H001", "new": "H002"}

# 可选进阶变体：考生 4 钟远勇（712 分）三批第 1 志愿 H002 -> 四批第 2 志愿 H004（批次滑档）
OPTIONAL_VARIANT = {"student_id": 4, "batch": 3, "choice_order": 1, "old": "H002",
                    "new_batch": 4, "new_order": 2, "new": "H004"}


# ---------------------------------------------------------------- 只读数据库
def query(sql):
    """只读 SELECT（mysql 客户端 --batch TSV 输出）。"""
    args = [MYSQL, "-uroot", "-p1234", "--default-character-set=utf8mb4",
            "--batch", "--raw", DB, "-e", sql]
    proc = subprocess.run(args, capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError("mysql 查询失败：" + proc.stderr.decode("utf-8", "replace"))
    text = proc.stdout.decode("utf-8", "replace").replace("\r\n", "\n").replace("\r", "\n")
    lines = [ln for ln in text.split("\n") if ln.strip() != ""]
    if not lines:
        return []
    header = lines[0].split("\t")
    rows = []
    for ln in lines[1:]:
        cells = ln.split("\t")
        rows.append({h: (cells[i] if i < len(cells) else "") for i, h in enumerate(header)})
    return rows


def load_catalog():
    cat = {}
    cat["junior_schools"] = [
        {"school_id": r["school_id"], "name": r["name"], "year": int(r["year"])}
        for r in query("SELECT school_id, name, year FROM junior_school ORDER BY school_id")
    ]
    cat["high_schools"] = [
        {"school_id": r["school_id"], "name": r["name"], "grade_type": int(r["grade_type"]),
         "recruit_batch": int(r["recruit_batch"]), "year": int(r["year"])}
        for r in query("SELECT school_id, name, grade_type, recruit_batch, year "
                       "FROM high_school ORDER BY school_id")
    ]
    cat["students"] = [
        {"student_id": int(r["student_id"]), "name": r["name"], "junior_id": r["junior_id"],
         "total_score": int(r["total_score"]), "tie_rank": int(r["tie_rank"])}
        for r in query("SELECT student_id, name, junior_id, total_score, tie_rank "
                       "FROM student ORDER BY student_id")
    ]
    cat["plans"] = [
        {"plan_id": int(r["plan_id"]), "high_school_id": r["high_school_id"], "batch": int(r["batch"]),
         "category": int(r["category"]), "initial_quota": int(r["initial_quota"]),
         "control_line": None if r["control_line"] in ("", "NULL") else int(r["control_line"])}
        for r in query("SELECT plan_id, high_school_id, batch, category, initial_quota, control_line "
                       "FROM admission_plan ORDER BY plan_id")
    ]
    cat["quotas"] = [
        {"plan_id": int(r["plan_id"]), "junior_id": r["junior_id"],
         "allocated_quota": int(r["allocated_quota"])}
        for r in query("SELECT plan_id, junior_id, allocated_quota FROM quota_allocation "
                       "ORDER BY plan_id, id")
    ]
    cat["qualifications"] = [
        {"student_id": int(r["student_id"]), "high_school_id": r["high_school_id"],
         "qualified": int(r["qualified"]), "exam_rank": int(r["exam_rank"])}
        for r in query("SELECT student_id, high_school_id, qualified, exam_rank "
                       "FROM admission_qualification ORDER BY id")
    ]
    cat["choices"] = [
        {"student_id": int(r["student_id"]), "batch": int(r["batch"]),
         "choice_order": int(r["choice_order"]), "target_school_id": r["target_school_id"]}
        for r in query("SELECT student_id, batch, choice_order, target_school_id "
                       "FROM application ORDER BY student_id, batch, choice_order")
    ]
    return cat


# ---------------------------------------------------------------- 写 Excel
def write_book(path, header, rows, quota=None):
    wb = Workbook()
    ws = wb.active
    ws.title = "data"
    ws.append(list(header))
    for row in rows:
        ws.append(list(row))
    if quota is not None:
        qs = wb.create_sheet("quota")
        qs.append(list(QUOTA_HEADER))
        for row in quota:
            qs.append(list(row))
    path.parent.mkdir(parents=True, exist_ok=True)
    wb.save(path)


def choices_rows(cat, variant=None):
    """把 application 变成 choices.xlsx 的行；variant 非空时改写唯一一条志愿。"""
    rows = []
    for c in cat["choices"]:
        row = [c["student_id"], c["batch"], c["choice_order"], c["target_school_id"]]
        if variant and c["student_id"] == variant["student_id"] \
                and c["batch"] == variant["batch"] \
                and c["choice_order"] == variant["choice_order"]:
            row[3] = variant["new"]
        rows.append(row)
    return rows


# 坏文件 1：students-bad.xlsx
# 表头正确，错误全部落在数据行上；编号/分数刻意避开库中已有值（101+ / 非库内分数），
# 因此「空库」和「已导完 A 套」的库都会得到完全相同的错误明细。
#   行2  total_score=800            -> 1002 超出取值范围：0~750
#   行4  junior_id=J999             -> 400 初中不存在：J999
#   行6  student_id=104 与行5重复   -> 1001 文件内考生编号重复：104
#   行6  (620,1) 与行5重复          -> 1005 与第 5 行同分且同分序号相同
#   行7  (620,1) 与行5重复          -> 1005 与第 5 行同分且同分序号相同
#   行8  name 为空                 -> 400 必填列不能为空
#   行9  student_id=0              -> 400 考生编号必须为正整数：0
#   行10 student_id=S01（文本）     -> 400 考生编号必须为正整数：S01
#   行11 total_score=六百五十分     -> 1002 必须为整数
#   行12 total_score=-10           -> 1002 超出取值范围：0~750
BAD_STUDENT_ROWS = [
    [101, "分数超上限考生", "J001", 800, 1],
    [102, "编号重复考生甲", "J001", 600, 1],
    [103, "初中不存在考生", "J999", 610, 1],
    [104, "编号重复考生乙", "J001", 620, 1],
    [104, "编号重复考生丙", "J001", 620, 1],
    [105, "同分同序考生", "J001", 620, 1],
    [106, None, "J001", 630, 1],
    [0, "编号为零考生", "J001", 640, 1],
    ["S01", "编号为文本考生", "J001", 650, 1],
    [107, "分数非数字考生", "J001", "六百五十分", 1],
    [108, "分数负值考生", "J001", -10, 1],
    [109, "正常对照考生", "J001", 590, 1],
]

# 坏文件 2：plans-bad-quota.xlsx
#   data  第 2 行 H099 高中不存在           -> 1004 高中不存在：H099
#   data  第 3 行 H001 批次1类别2 不匹配     -> 400 批次与计划类别不匹配：第 1 批应为类别 1
#   quota 第 3 行 J001 与第 2 行重复        -> 400 文件内名额分配初中重复：J001
#   binding 第 1 个 sheet 有 2 行计划        -> 400 quota 工作表仅支持配合单条招生计划导入
BAD_PLAN_ROWS = [["H099", 1, 1, 40, 712], ["H001", 1, 2, 40, 712]]
BAD_PLAN_QUOTA_ROWS = [["J001", 100], ["J001", 50]]


# ---------------------------------------------------------------- 离线复刻校验
def _to_int(text):
    try:
        value = float(text)
        if value != int(value):
            return None
        return int(value)
    except (TypeError, ValueError):
        return None


def simulate_students_import_errors(rows, junior_ids, db_student_ids=(), db_tie_keys=()):
    """复刻 ExcelImportService 对 students 实体的校验（格式 + 业务），返回错误清单。

    对应代码：
      validateRows(ExcelImportService.java:291)  —— 格式错误（先于业务错误，“行号=Excel 行号”）
      formatCode(:336)                          —— students.total_score 归 1002，其余 400
      validateStudents(:402)                    —— 1001 编号重复 / 400 编号非正整数 / 400 初中不存在 / 1005 同分同序

    db_student_ids / db_tie_keys 用于模拟「库中已存在」分支；传入空集合表示空库。
    """
    errors = []
    valid_rows = []
    for idx, row in enumerate(rows):
        excel_row = idx + 2  # 第 1 行是表头
        sid, name, junior, score, tie = row
        row_errors = []
        for col, value in (("student_id", sid), ("name", name), ("junior_id", junior),
                           ("total_score", score), ("tie_rank", tie)):
            text = "" if value is None else str(value).strip()
            if text == "":
                row_errors.append((400, excel_row, col, "必填列不能为空"))
                continue
            if col in ("total_score", "tie_rank"):
                number = _to_int(text)
                if number is None:
                    code = 1002 if col == "total_score" else 400
                    row_errors.append((code, excel_row, col, "必须为整数"))
                    continue
                if col == "total_score" and not (0 <= number <= 750):
                    row_errors.append((1002, excel_row, col, "超出取值范围：0~750"))
                if col == "tie_rank" and number < 1:
                    row_errors.append((400, excel_row, col, "超出取值范围：需大于等于 1"))
        if row_errors:
            errors.extend(row_errors)
        else:
            valid_rows.append((excel_row, row))

    seen_ids, tie_seen = set(), {}
    for excel_row, (sid, name, junior, score, tie) in valid_rows:
        raw_id = str(sid).strip()
        student_id = _to_int(raw_id)
        if raw_id in seen_ids:
            errors.append((1001, excel_row, "student_id", "文件内考生编号重复：" + raw_id))
        else:
            seen_ids.add(raw_id)
            if student_id is not None and student_id > 0 and student_id in db_student_ids:
                errors.append((1001, excel_row, "student_id", "考生编号已存在：" + raw_id))
        if student_id is None or student_id <= 0:
            errors.append((400, excel_row, "student_id", "考生编号必须为正整数：" + raw_id))
        raw_junior = str(junior).strip()
        if raw_junior and raw_junior not in junior_ids:
            errors.append((400, excel_row, "junior_id", "初中不存在：" + raw_junior))
        score_int = int(float(str(score)))
        tie_int = int(float(str(tie)))
        key = "%d#%d" % (score_int, tie_int)
        if key in tie_seen:
            errors.append((1005, excel_row, "tie_rank",
                           "与第 %d 行同分且同分序号相同（%d 分 / 序号 %d）"
                           % (tie_seen[key], score_int, tie_int)))
            continue
        tie_seen[key] = excel_row
        if (score_int, tie_int) in db_tie_keys:
            errors.append((1005, excel_row, "tie_rank",
                           "库中已存在同分且同分序号相同的考生（%d 分 / 序号 %d）"
                           % (score_int, tie_int)))
    return errors


def simulate_plans_import_errors(plan_rows, quota_rows, high_schools, db_plan_keys=()):
    """复刻 ExcelImportService 对 plans 实体的校验（业务 + quota 工作表 + 绑定）。

    对应代码：validatePlans(:449)、validateQuotaSheet(:615)、validateQuotaBinding(:641)。
    high_schools: {school_id: recruit_batch}；db_plan_keys: 库中已存在的 (高中,批次,类别) 组合。
    """
    errors = []
    seen = set()
    for idx, (high_id, batch, category, quota, control) in enumerate(plan_rows):
        excel_row = idx + 2
        recruit = high_schools.get(high_id)
        if recruit is None:
            errors.append((1004, excel_row, "high_school_id", "高中不存在：" + high_id))
            continue
        if batch in (1, 2) and recruit != 3:
            errors.append((1004, excel_row, "batch",
                           "该高中不接收第 %d 批（仅第三批高中可设）" % batch))
        elif batch == 3 and recruit != 3:
            errors.append((1004, excel_row, "batch",
                           "批次与高中统招接收批次不符：该高中为第 %d 批" % recruit))
        elif batch == 4 and recruit != 4:
            errors.append((1004, excel_row, "batch",
                           "批次与高中统招接收批次不符：该高中为第 %d 批" % recruit))
        expected_category = batch if batch <= 2 else 3
        if category != expected_category:
            errors.append((400, excel_row, "category",
                           "批次与计划类别不匹配：第 %d 批应为类别 %d" % (batch, expected_category)))
        key = (high_id, batch, category)
        if key in seen:
            errors.append((400, excel_row, "high_school_id", "文件内同一高中同批次同类别计划重复"))
        else:
            seen.add(key)
            if key in db_plan_keys:
                errors.append((400, excel_row, "high_school_id",
                               "库中已存在该高中同批次同类别计划"))
    # quota 工作表
    seen_junior = set()
    for idx, (junior_id, allocated) in enumerate(quota_rows):
        excel_row = idx + 2
        if junior_id in seen_junior:
            errors.append((400, excel_row, "junior_id", "文件内名额分配初中重复：" + junior_id))
        else:
            seen_junior.add(junior_id)
    # quota 绑定
    if quota_rows:
        if len(plan_rows) != 1:
            errors.append((400, 2, "high_school_id", "quota 工作表仅支持配合单条招生计划导入"))
        else:
            batch = plan_rows[0][1]
            if batch != 2:
                errors.append((400, 2, "batch", "quota 名额分配表仅适用于第二批计划"))
    return errors


# ---------------------------------------------------------------- 导出
def export(cat):
    if OUT_DIR.exists():
        shutil.rmtree(OUT_DIR)
    a_dir, b_dir, bad_dir, opt_dir = (OUT_DIR / "A", OUT_DIR / "B",
                                      OUT_DIR / "bad", OUT_DIR / "optional")
    for d in (a_dir, b_dir, bad_dir, opt_dir):
        d.mkdir(parents=True, exist_ok=True)

    plan_names = ["plans-%02d.xlsx" % i for i in range(1, len(cat["plans"]) + 1)]

    # ---- A 套 ----
    write_book(a_dir / "junior-schools.xlsx", HEADERS["schools-junior"],
               [[s["school_id"], s["name"], s["year"]] for s in cat["junior_schools"]])
    write_book(a_dir / "high-schools.xlsx", HEADERS["schools-high"],
               [[s["school_id"], s["name"], s["grade_type"], s["recruit_batch"], s["year"]]
                for s in cat["high_schools"]])
    write_book(a_dir / "students.xlsx", HEADERS["students"],
               [[s["student_id"], s["name"], s["junior_id"], s["total_score"], s["tie_rank"]]
                for s in cat["students"]])

    # 计划：按 plan_id 升序逐个成文件；batch=2 的计划单独成文件并带 quota 工作表
    # （validateQuotaBinding 要求：带 quota 时第 1 个 sheet 只能有 1 行且 batch=2）
    for idx, p in enumerate(cat["plans"], start=1):
        rows = [[p["high_school_id"], p["batch"], p["category"], p["initial_quota"],
                 p["control_line"]]]
        quota = None
        if p["batch"] == 2:
            qrows = [[q["junior_id"], q["allocated_quota"]]
                     for q in cat["quotas"] if q["plan_id"] == p["plan_id"]]
            if not qrows:
                raise RuntimeError("第二批计划 %d 没有名额分配行，无法生成带 quota 的文件" % p["plan_id"])
            quota = qrows
        write_book(a_dir / plan_names[idx - 1], HEADERS["plans"], rows, quota)

    write_book(a_dir / "qualifications.xlsx", HEADERS["qualifications"],
               [[q["student_id"], q["high_school_id"], q["qualified"], q["exam_rank"]]
                for q in cat["qualifications"]])
    write_book(a_dir / "choices.xlsx", HEADERS["choices"], choices_rows(cat))

    # ---- B 套：除 choices.xlsx 外与 A 套逐字节相同 ----
    for name in ["junior-schools.xlsx", "high-schools.xlsx", "students.xlsx",
                 "qualifications.xlsx"] + plan_names:
        shutil.copyfile(a_dir / name, b_dir / name)
    write_book(b_dir / "choices.xlsx", HEADERS["choices"], choices_rows(cat, B_VARIANT))

    # ---- 可选进阶变体（批次滑档）：只提供 choices.xlsx，其余文件沿用 A 套 ----
    rows = []
    for c in cat["choices"]:
        if c["student_id"] == OPTIONAL_VARIANT["student_id"] \
                and c["batch"] == OPTIONAL_VARIANT["batch"] \
                and c["choice_order"] == OPTIONAL_VARIANT["choice_order"]:
            rows.append([c["student_id"], OPTIONAL_VARIANT["new_batch"],
                         OPTIONAL_VARIANT["new_order"], OPTIONAL_VARIANT["new"]])
        else:
            rows.append([c["student_id"], c["batch"], c["choice_order"], c["target_school_id"]])
    write_book(opt_dir / "choices-batch-slide.xlsx", HEADERS["choices"], rows)

    # ---- 坏文件 ----
    write_book(bad_dir / "students-bad.xlsx", HEADERS["students"], BAD_STUDENT_ROWS)
    write_book(bad_dir / "plans-bad-quota.xlsx", HEADERS["plans"],
               BAD_PLAN_ROWS, BAD_PLAN_QUOTA_ROWS)


# ---------------------------------------------------------------- 自检
def read_book(path):
    wb = load_workbook(path, data_only=True)
    sheets = {}
    for ws in wb.worksheets:
        rows = []
        for row in ws.iter_rows(values_only=True):
            rows.append(["" if v is None else v for v in row])
        sheets[ws.title] = rows
    return sheets


def check(cat):
    problems = []
    a_dir, b_dir, bad_dir = OUT_DIR / "A", OUT_DIR / "B", OUT_DIR / "bad"
    plan_names = ["plans-%02d.xlsx" % i for i in range(1, len(cat["plans"]) + 1)]
    expected_files = ["junior-schools.xlsx", "high-schools.xlsx", "students.xlsx"] + \
                     plan_names + ["qualifications.xlsx", "choices.xlsx"]
    for name in expected_files:
        if not (a_dir / name).exists():
            problems.append("缺少文件 A/" + name)
        if not (b_dir / name).exists():
            problems.append("缺少文件 B/" + name)

    # 1) 表头 / sheet 名 / 行数
    header_expect = {
        "junior-schools.xlsx": (HEADERS["schools-junior"], len(cat["junior_schools"])),
        "high-schools.xlsx": (HEADERS["schools-high"], len(cat["high_schools"])),
        "students.xlsx": (HEADERS["students"], len(cat["students"])),
        "qualifications.xlsx": (HEADERS["qualifications"], len(cat["qualifications"])),
        "choices.xlsx": (HEADERS["choices"], len(cat["choices"])),
    }
    for name in plan_names:
        header_expect[name] = (HEADERS["plans"], 1)
    for name, (header, row_count) in header_expect.items():
        for tag, d in (("A", a_dir), ("B", b_dir)):
            path = d / name
            if not path.exists():
                continue
            sheets = read_book(path)
            if "data" not in sheets:
                problems.append("%s/%s 缺少名为 data 的第 1 个 sheet" % (tag, name))
                continue
            rows = sheets["data"]
            if rows[0] != header:
                problems.append("%s/%s 表头不符：%s" % (tag, name, rows[0]))
            body = [r for r in rows[1:] if any(str(v).strip() for v in r)]
            if len(body) != row_count:
                problems.append("%s/%s 数据行数 %d != 库中 %d" % (tag, name, len(body), row_count))
    print("[1] 表头 / sheet 名 / 行数：%s" % ("通过" if not problems else "见下方问题"))

    # 2) plans 文件与 quota 工作表
    for idx, p in enumerate(cat["plans"], start=1):
        name = plan_names[idx - 1]
        path = a_dir / name
        if not path.exists():
            continue
        sheets = read_book(path)
        has_quota = "quota" in sheets
        if p["batch"] == 2:
            if not has_quota:
                problems.append("%s 是第二批计划但缺少 quota 工作表" % name)
            else:
                if sheets["quota"][0] != QUOTA_HEADER:
                    problems.append("%s quota 表头不符：%s" % (name, sheets["quota"][0]))
                expect = [[q["junior_id"], q["allocated_quota"]]
                          for q in cat["quotas"] if q["plan_id"] == p["plan_id"]]
                if sheets["quota"][1:] != expect:
                    problems.append("%s quota 行与库不一致：%s != %s"
                                    % (name, sheets["quota"][1:], expect))
        elif has_quota:
            problems.append("%s 非第二批计划却带了 quota 工作表" % name)
        body = [r for r in sheets["data"][1:] if any(str(v).strip() for v in r)]
        if len(body) != 1:
            problems.append("%s 第 1 个 sheet 计划行数 %d != 1" % (name, len(body)))
    print("[2] plans 文件与 quota 工作表：%s" % ("通过" if not problems else "见下方问题"))

    # 3) A / B 逐文件比对
    same, diff = [], []
    for name in expected_files:
        pa, pb = a_dir / name, b_dir / name
        if not (pa.exists() and pb.exists()):
            continue
        if pa.read_bytes() == pb.read_bytes():
            same.append(name)
        else:
            diff.append(name)
    if diff != ["choices.xlsx"]:
        problems.append("A/B 存在差异的文件与预期不符：%s（预期仅 choices.xlsx）" % diff)
    print("[3] A/B 逐文件字节比对：相同 %d 个，差异 %s" % (len(same), diff or "无"))

    # 4) B 套只改了一条志愿
    a_choices = read_book(a_dir / "choices.xlsx")["data"]
    b_choices = read_book(b_dir / "choices.xlsx")["data"]
    if len(a_choices) != len(b_choices):
        problems.append("A/B choices 行数不同：%d != %d" % (len(a_choices), len(b_choices)))
    changed = [(ra, rb) for ra, rb in zip(a_choices[1:], b_choices[1:]) if ra != rb]
    if len(changed) != 1:
        problems.append("B 套 choices 改动行数 = %d（预期 1）" % len(changed))
    else:
        ra, rb = changed[0]
        expect = [B_VARIANT["student_id"], B_VARIANT["batch"], B_VARIANT["choice_order"], B_VARIANT["new"]]
        if rb != expect:
            problems.append("B 套改动行内容异常：%s" % rb)
        schools = {s["school_id"]: s for s in cat["high_schools"]}
        target = schools.get(rb[3])
        if target is None:
            problems.append("B 套改动指向不存在的高中：%s" % rb[3])
        else:
            need = 4 if rb[1] == 4 else 3
            if target["recruit_batch"] != need:
                problems.append("B 套改动的批次与高中接收批次不符")
        used = [r[3] for r in b_choices[1:] if r[0] == rb[0] and r[1] == rb[1]]
        if len(used) != len(set(used)):
            problems.append("B 套改动后同一考生同批次重复填报同一高中")
        if rb[2] > CHOICE_LIMIT[rb[1]]:
            problems.append("B 套改动后志愿序号超出批次上限")
        print("[4] B 套唯一改动：%s -> %s" % (ra, rb))

    # 5) 坏文件：复刻导入校验，核对错误清单
    junior_ids = {s["school_id"] for s in cat["junior_schools"]}
    bad_rows = [r for r in read_book(bad_dir / "students-bad.xlsx")["data"][1:] if any(r)]
    got = simulate_students_import_errors(bad_rows, junior_ids)
    expected_bad = [
        (1002, 2, "total_score", "超出取值范围：0~750"),
        (400, 8, "name", "必填列不能为空"),
        (1002, 11, "total_score", "必须为整数"),
        (1002, 12, "total_score", "超出取值范围：0~750"),
        (400, 4, "junior_id", "初中不存在：J999"),
        (1001, 6, "student_id", "文件内考生编号重复：104"),
        (1005, 6, "tie_rank", "与第 5 行同分且同分序号相同（620 分 / 序号 1）"),
        (1005, 7, "tie_rank", "与第 5 行同分且同分序号相同（620 分 / 序号 1）"),
        (400, 9, "student_id", "考生编号必须为正整数：0"),
        (400, 10, "student_id", "考生编号必须为正整数：S01"),
    ]
    if got != expected_bad:
        problems.append("students-bad.xlsx 错误清单与预期不一致：\n  实际=%s\n  预期=%s"
                        % (got, expected_bad))
    else:
        print("[5] bad/students-bad.xlsx 命中 %d 条错误：" % len(got))
        for code, row, field, msg in got:
            print("      行%-3d code=%-4s 列=%-11s %s" % (row, code, field, msg))

    bad_plans = read_book(bad_dir / "plans-bad-quota.xlsx")
    plan_rows = [r for r in bad_plans["data"][1:] if any(r)]
    quota_rows = [r for r in bad_plans["quota"][1:] if any(r)]
    recruit = {s["school_id"]: s["recruit_batch"] for s in cat["high_schools"]}
    got2 = simulate_plans_import_errors(plan_rows, quota_rows, recruit)
    expected_bad2 = [
        (1004, 2, "high_school_id", "高中不存在：H099"),
        (400, 3, "category", "批次与计划类别不匹配：第 1 批应为类别 1"),
        (400, 3, "junior_id", "文件内名额分配初中重复：J001"),
        (400, 2, "high_school_id", "quota 工作表仅支持配合单条招生计划导入"),
    ]
    if got2 != expected_bad2:
        problems.append("plans-bad-quota.xlsx 错误清单与预期不一致：\n  实际=%s\n  预期=%s"
                        % (got2, expected_bad2))
    else:
        print("[6] bad/plans-bad-quota.xlsx 命中 %d 条错误：" % len(got2))
        for code, row, field, msg in got2:
            print("      行%-3d code=%-4s 列=%-11s %s" % (row, code, field, msg))

    # 6) 文件清单
    print("[7] 文件清单：")
    for d in (a_dir, b_dir, bad_dir, OUT_DIR / "optional"):
        for f in sorted(d.glob("*.xlsx")):
            sheets = read_book(f)
            rows = [r for r in sheets["data"][1:] if any(str(v).strip() for v in r)]
            extra = "，含 quota 工作表(%d 行)" % len(
                [r for r in sheets["quota"][1:] if any(str(v).strip() for v in r)]) if "quota" in sheets else ""
            print("      %-40s data %3d 行%s" % (f.relative_to(OUT_DIR), len(rows), extra))

    print("-" * 78)
    if problems:
        print("自检未通过：")
        for p in problems:
            print("  * " + p)
        return 1
    print("自检全部通过。")
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="只自检，不重新导出")
    args = ap.parse_args()
    cat = load_catalog()
    if not args.check:
        export(cat)
        print("已导出到 %s" % OUT_DIR)
    return check(cat)


if __name__ == "__main__":
    sys.exit(main())
