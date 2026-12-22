package com.gzhu.admission.service;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.DemoResetResultDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.statewriter.StateWriter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 演示库重置服务：清空演示库的全部基础数据与运行记录，使现场可以重新导入新一版数据。
 *
 * <p>口径说明：
 * <ul>
 *   <li>重置是<b>显式</b>动作（用户在数据管理页点确认后调用），与 R-J02「不得静默修改」不冲突：
 *       被清掉的数据属于旧一版演示数据，重置后重新导入即为新一版数据。</li>
 *   <li>重置会一并删除运行记录，因此 SnapshotGuard 的「已完成运行禁止修改」限制不会挡住重置。</li>
 *   <li>安全阀：只有演示库（admission_db）可被重置，别的库一律拒绝；大库 profile 下本服务所在控制器
 *       根本不会注册（见 DemoController 的 @Profile("!large")）。</li>
 *   <li>执行前请先做备份（scripts/backup-demo-db.sql）。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoDataResetService {

    /** 允许重置的数据库名（演示小库） */
    public static final String DEMO_DB_NAME = "admission_db";

    /**
     * 13 张表的清空顺序：先子表后父表，严格满足外键约束（sql/01-schema.sql）。
     */
    private static final List<String> TABLES = List.of(
            "transfer_detail",     // FK -> transfer_log, junior_school
            "transfer_log",        // FK -> simulation_run, admission_plan
            "admission_log",       // FK -> simulation_run, admission_plan, student
            "admission_result",    // FK -> simulation_run, student, admission_plan
            "run_plan_balance",    // FK -> simulation_run, admission_plan, junior_school
            "simulation_run",      // 无外键
            "application",         // FK -> student, high_school（志愿）
            "admission_qualification", // FK -> student, high_school
            "quota_allocation",    // FK -> admission_plan, junior_school
            "admission_plan",      // FK -> high_school
            "student",             // FK -> junior_school
            "high_school",         // 无外键
            "junior_school");      // 无外键

    /** 需要把自增列重新从 1 开始的表（保证导入后 plan_id / student_id 与原始演示数据一致） */
    private static final List<String> AUTO_INCREMENT_TABLES = List.of(
            "transfer_detail", "transfer_log", "admission_log", "admission_result",
            "run_plan_balance", "simulation_run", "application", "admission_qualification",
            "quota_allocation", "admission_plan", "student");

    private final JdbcTemplate jdbcTemplate;
    /** 运行态写入器：重置后需清空其内存态（run 状态缓存），否则复用的 runId 会被 S6 只读封版拒绝 */
    private final StateWriter stateWriter;

    /**
     * 清空演示库。幂等：重复调用结果一致（第二次各表删除行数为 0）。
     *
     * @return 清空统计
     */
    @Transactional
    public DemoResetResultDTO reset() {
        String dbName = currentDatabase();
        if (!DEMO_DB_NAME.equals(dbName)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "当前数据库为 " + dbName + "，不是演示库 " + DEMO_DB_NAME + "，已拒绝重置");
        }

        Map<String, Integer> deleted = new LinkedHashMap<>();
        int total = 0;
        for (String table : TABLES) {
            int rows = jdbcTemplate.update("DELETE FROM `" + table + "`");
            deleted.put(table, rows);
            total += rows;
        }
        // 说明：MySQL 的 DDL 会隐式提交，此处 ALTER 已把上面的删除一并提交，
        // 因此删除是原子的，而自增重置属于「尽力而为」的收尾动作。
        for (String table : AUTO_INCREMENT_TABLES) {
            try {
                jdbcTemplate.execute("ALTER TABLE `" + table + "` AUTO_INCREMENT = 1");
            } catch (RuntimeException e) {
                log.warn("重置表 {} 自增序列失败：{}", table, e.getMessage());
            }
        }

        // 数据库已清空且 run 自增归 1，下一次运行会复用 runId；
        // 必须同步清空运行时内存态，否则新运行会命中旧缓存里的「已完成」状态而被拒绝。
        stateWriter.resetRuntimeState();

        log.info("演示库 {} 已重置：删除 {} 行，涉及 {} 张表", dbName, total, TABLES.size());
        return new DemoResetResultDTO(dbName, TABLES.size(), total, deleted);
    }

    /** 当前连接的数据库名。 */
    private String currentDatabase() {
        String db = jdbcTemplate.queryForObject("SELECT DATABASE()", String.class);
        return db == null ? "" : db;
    }
}
