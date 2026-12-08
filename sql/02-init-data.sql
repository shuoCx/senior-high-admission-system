-- =============================================================
-- 02-init-data.sql · 初始化数据说明脚本（可执行，不写入任何业务数据）
-- 简化广州中考公办高中录取模拟系统
-- =============================================================
-- 一、为什么本文件没有 INSERT
--   sql/01-schema.sql 定义的 13 张表中不含“字典表”：
--   梯度线（G1、G1-Delta……）、全市最低控制线 L、批次定义都不是落表数据，
--   而是每次模拟运行时随请求传入的规则参数（R-B01~R-B04、R-B07）。
--
--   参数来源：前端调用 POST /api/runs，请求体形如 {"g1":712,"delta":40,"l":492}；
--   后端把参数随运行存档到 simulation_run.params_json（R-J01），
--   因此历史运行的参数可追溯，无需在数据库里另建参数表。
--
-- 二、数据装载顺序
--   1) sql/01-schema.sql      建库 admission_db + 13 张表（IF NOT EXISTS，可重复执行）
--   2) sql/02-init-data.sql   本文件：仅说明参数来源，不插入数据
--   3) sql/03-sample-data.sql 虚构模拟数据，由数据生成器产出：
--        mvn -f backend/pom.xml compile exec:java \
--            -Dexec.mainClass=com.gzhu.admission.generator.DataGenerator \
--            -Dexec.args="--profile small"
--      生成器可重复执行（R-I07：保存随机种子），同一 seed 输出逐字节一致；
--      脚本自带 DELETE，可反复导入。
--
-- 三、执行方式（PowerShell 不支持 < 重定向，统一用 mysql 的 source 命令）
--   mysql --default-character-set=utf8mb4 -uroot -p -e "source sql/01-schema.sql"
--   mysql --default-character-set=utf8mb4 -uroot -p -e "source sql/02-init-data.sql"
--   mysql --default-character-set=utf8mb4 -uroot -p -e "source sql/03-sample-data.sql"
-- =============================================================

SET NAMES utf8mb4;
USE `admission_db`;

SELECT '02-init-data: parameters are passed via POST /api/runs {g1,delta,l}' AS note;
