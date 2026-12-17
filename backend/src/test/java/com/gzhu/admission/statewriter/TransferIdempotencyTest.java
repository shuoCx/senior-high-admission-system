package com.gzhu.admission.statewriter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.HighSchool;
import com.gzhu.admission.entity.JuniorSchool;
import com.gzhu.admission.entity.RunPlanBalance;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.entity.TransferDetail;
import com.gzhu.admission.entity.TransferLog;
import com.gzhu.admission.mapper.AdmissionPlanMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import com.gzhu.admission.mapper.JuniorSchoolMapper;
import com.gzhu.admission.mapper.RunPlanBalanceMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.TransferDetailMapper;
import com.gzhu.admission.mapper.TransferLogMapper;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 结转流水与幂等实测（C · issue #27 [W15][C]）—— 产物 1/3。
 *
 * <p>与 testsupport 下的纯内存替身测试不同，本类用<b>真实的 MyBatis-Plus Mapper +
 * 真实 MySQL</b> 跑完整链路，验证落库层 R-H08 幂等（重复结转不加额、流水不重复插行）：
 * <ol>
 *   <li>transfer()：同一 (runId, fromPlanId) 执行两次，
 *       断言 transfer_log 只有 1 行、去向余额只加一次（UNIQUE(run_id, from_plan_id) 兜底）。</li>
 *   <li>transferBatch()：二批按初中明细结转重复执行，
 *       断言 transfer_detail 不重复插行、金额汇总不变。</li>
 *   <li>守恒：initial + transferred_in - admitted = remaining（R-L04）逐行成立。</li>
 * </ol>
 *
 * <p><b>数据隔离</b>：类标注 {@link Transactional}，每个用例结束自动回滚，
 * 夹具里的 run/plan/balance 不会污染 admission_db；测试用固定的高位 ID（9xxxxxx）
 * 避免与样例数据冲突。</p>
 *
 * <p><b>运行条件</b>：需本机 MySQL 已启动且执行过 sql/01-schema.sql（库 admission_db）。
 * 配置见 application-dev.yml / application-local.yml（本机密码放 local，不提交）。</p>
 */
@SpringBootTest
@Transactional
@DisplayName("结转流水与幂等实测（真实 Mapper + MySQL，issue #27）")
class TransferIdempotencyTest {

    @Autowired private SimulationRunMapper runMapper;
    @Autowired private HighSchoolMapper highSchoolMapper;
    @Autowired private JuniorSchoolMapper juniorSchoolMapper;
    @Autowired private AdmissionPlanMapper planMapper;
    @Autowired private RunPlanBalanceMapper balanceMapper;
    @Autowired private TransferLogMapper transferLogMapper;
    @Autowired private TransferDetailMapper transferDetailMapper;
    @Autowired private StateWriter stateWriter;

    private static final long RUN_ID = 9_000_001L;
    private static final long FROM_PLAN_BATCH1 = 9_000_101L;
    private static final long FROM_PLAN_BATCH2 = 9_000_201L;
    private static final long TO_PLAN = 9_000_301L;
    private static final String HS_ID = "TESTHS";
    private static final String J1 = "TESTJ1";
    private static final String J2 = "TESTJ2";

    @BeforeEach
    void seedFixtures() {
        // 幂等：重复执行夹具清理（事务内，正常只跑一次）
        transferDetailMapper.delete(new LambdaQueryWrapper<TransferDetail>()
                .inSql(TransferDetail::getTransferId,
                        "SELECT transfer_id FROM transfer_log WHERE run_id = " + RUN_ID));
        transferLogMapper.delete(new LambdaQueryWrapper<TransferLog>().eq(TransferLog::getRunId, RUN_ID));
        balanceMapper.delete(new LambdaQueryWrapper<RunPlanBalance>().eq(RunPlanBalance::getRunId, RUN_ID));
        planMapper.delete(new LambdaQueryWrapper<AdmissionPlan>()
                .in(AdmissionPlan::getPlanId, List.of(FROM_PLAN_BATCH1, FROM_PLAN_BATCH2, TO_PLAN)));
        highSchoolMapper.deleteById(HS_ID);
        juniorSchoolMapper.delete(new LambdaQueryWrapper<JuniorSchool>()
                .in(JuniorSchool::getSchoolId, List.of(J1, J2)));
        runMapper.deleteById(RUN_ID);

        // junior_school：run_plan_balance.junior_id 有外键 fk_balance_junior 指向它，须先建
        for (String jid : List.of(J1, J2)) {
            JuniorSchool js = new JuniorSchool();
            js.setSchoolId(jid);
            js.setName("幂等测试初中-" + jid);
            js.setYear(2026);
            juniorSchoolMapper.insert(js);
        }

        HighSchool hs = new HighSchool();
        hs.setSchoolId(HS_ID);
        hs.setName("幂等测试高中");
        hs.setGradeType(1);
        hs.setRecruitBatch(3);
        hs.setYear(2026);
        highSchoolMapper.insert(hs);

        SimulationRun run = new SimulationRun();
        run.setRunId(RUN_ID);
        run.setRunNo("IDEMPOTENCY-TEST");
        run.setStatus(1); // 进行中
        runMapper.insert(run);

        insertPlan(FROM_PLAN_BATCH1, 1);
        insertPlan(FROM_PLAN_BATCH2, 2);
        insertPlan(TO_PLAN, 3);
    }

    private void insertPlan(long planId, int batch) {
        AdmissionPlan plan = new AdmissionPlan();
        plan.setPlanId(planId);
        plan.setYear(2026);
        plan.setHighSchoolId(HS_ID);
        plan.setBatch(batch);
        plan.setCategory(batch == 2 ? 2 : (batch == 1 ? 1 : 3));
        plan.setInitialQuota(10);
        plan.setControlLine(batch == 1 ? 700 : null);
        planMapper.insert(plan);
    }

    /** 初始化余额：来源批 5、目标批 2，二批按初中 2+1 */
    private void initBalances() {
        PlanBalanceInit b1 = init(FROM_PLAN_BATCH1, null, 5);
        PlanBalanceInit b2j1 = init(FROM_PLAN_BATCH2, J1, 2);
        PlanBalanceInit b2j2 = init(FROM_PLAN_BATCH2, J2, 1);
        PlanBalanceInit target = init(TO_PLAN, null, 2);
        stateWriter.initBalances(RUN_ID, List.of(b1, b2j1, b2j2, target));
    }

    private static PlanBalanceInit init(long planId, String juniorId, int quota) {
        PlanBalanceInit p = new PlanBalanceInit();
        p.setPlanId(planId);
        p.setJuniorId(juniorId);
        p.setInitialQuota(quota);
        return p;
    }

    @Test
    @DisplayName("transfer 幂等：重复结转两次，流水仅 1 行、去向余额只加一次（R-H08）")
    void transferIsIdempotentOnRealDb() {
        initBalances();

        TransferCmd cmd = new TransferCmd();
        cmd.setRunId(RUN_ID);
        cmd.setFromPlanId(FROM_PLAN_BATCH1);
        cmd.setToPlanId(TO_PLAN);
        cmd.setAmount(3);

        stateWriter.transfer(cmd);   // 第一次：应成功加额 2+3=5
        stateWriter.transfer(cmd);   // 第二次：应被 UNIQUE 兜底安全忽略

        long logRows = transferLogMapper.selectCount(new LambdaQueryWrapper<TransferLog>()
                .eq(TransferLog::getRunId, RUN_ID).eq(TransferLog::getFromPlanId, FROM_PLAN_BATCH1));
        assertEquals(1L, logRows, "重复执行不得产生第二条 transfer_log（R-H08）");

        RunPlanBalance to = balanceMapper.selectOne(new LambdaQueryWrapper<RunPlanBalance>()
                .eq(RunPlanBalance::getRunId, RUN_ID)
                .eq(RunPlanBalance::getPlanId, TO_PLAN)
                .isNull(RunPlanBalance::getJuniorId));
        assertEquals(5, to.getRemaining(), "去向余额只加一次：2 + 3 = 5（重复执行不加额）");
        assertEquals(3, to.getTransferredIn(), "transferred_in 只累加一次");
        assertEquals(to.getInitialQuota() + to.getTransferredIn() - to.getAdmittedCount(),
                to.getRemaining(), "R-L04 守恒式逐行成立");
    }

    @Test
    @DisplayName("transferBatch 幂等：二批明细重复结转，transfer_detail 不重复插行")
    void transferBatchDetailIsIdempotentOnRealDb() {
        initBalances();

        TransferBatchCmd cmd = new TransferBatchCmd();
        cmd.setRunId(RUN_ID);
        cmd.setFromPlanId(FROM_PLAN_BATCH2);
        cmd.setToPlanId(TO_PLAN);
        cmd.setAmount(3);
        cmd.setDetails(List.of(
                new TransferBatchDetail(J1, 2),
                new TransferBatchDetail(J2, 1)));

        stateWriter.transferBatch(cmd);
        stateWriter.transferBatch(cmd); // 重复：整笔结转被忽略，明细不得重复插行

        TransferLog log = transferLogMapper.selectOne(new LambdaQueryWrapper<TransferLog>()
                .eq(TransferLog::getRunId, RUN_ID).eq(TransferLog::getFromPlanId, FROM_PLAN_BATCH2));
        assertEquals(1L, transferLogMapper.selectCount(new LambdaQueryWrapper<TransferLog>()
                .eq(TransferLog::getRunId, RUN_ID).eq(TransferLog::getFromPlanId, FROM_PLAN_BATCH2)),
                "二批流水仅 1 行");

        List<TransferDetail> details = transferDetailMapper.selectList(
                new LambdaQueryWrapper<TransferDetail>().eq(TransferDetail::getTransferId, log.getTransferId()));
        assertEquals(2, details.size(), "transfer_detail 不重复插行（J1/J2 各一行）");
        int sum = details.stream().mapToInt(TransferDetail::getAmount).sum();
        assertEquals(3, sum, "明细金额汇总 = 流水金额（R-H03）");

        RunPlanBalance to = balanceMapper.selectOne(new LambdaQueryWrapper<RunPlanBalance>()
                .eq(RunPlanBalance::getRunId, RUN_ID)
                .eq(RunPlanBalance::getPlanId, TO_PLAN)
                .isNull(RunPlanBalance::getJuniorId));
        assertEquals(5, to.getRemaining(), "二批结转后去向余额只加一次：2 + 3 = 5");
    }
}
