package com.gzhu.admission.statewriter;

import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferCmd;

import java.util.List;

/**
 * StateWriter 契约（引擎 ↔ 数据库责任边界）。
 *
 * <p>本接口是 B（引擎）与 C（落库）的唯一责任分界：B 只调用、C 只实现。
 * 引擎算错归 B，落库错归 C，看接口两侧定位。引擎为纯内存算法层：
 * 输入输出全 DTO，数据库读写只经本接口。</p>
 *
 * <p>硬条款（docs/contracts/api-contract.md §3）：
 * <ul>
 *   <li>S1 admit 三写合一：余额更新 + AdmissionResult + AdmissionLog 同事务，任一失败整体回滚</li>
 *   <li>S2 skip 只写 AdmissionLog，不改任何余额与结果</li>
 *   <li>S3 transfer / transferBatch 幂等：同一 (runId, fromPlanId) 只成功一次，
 *       重复执行不加额（DB 层 UNIQUE(run_id, from_plan_id) 兜底）</li>
 *   <li>S4 日志允许批量缓冲（1000 行/批），finish 前 flush 完毕；缓冲不适用于 admit 的结果写</li>
 *   <li>S5 失败语义：抛 StateWriteException 后引擎立即中止整个 run，宁停勿错</li>
 *   <li>S6 finish 触发统计生成并做一致性复核；run 状态迁移「完成」，此后该 run 输入只读</li>
 * </ul></p>
 */
public interface StateWriter {

    /**
     * 运行开始，一次性初始化全部余额行（R-J01 快照）。
     *
     * <p>落库映射：批量 INSERT run_plan_balance，每计划一行，
     * 二批每名额行一行（juniorId 非空）；remaining = initialQuota，
     * transferredIn = 0，admittedCount = 0。</p>
     *
     * @param runId 运行标识（simulation_run 行须已存在且状态为进行中）
     * @param inits 全部计划及二批名额行的初始余额
     */
    void initBalances(Long runId, List<PlanBalanceInit> inits);

    /**
     * 每次录取调用（契约 S1 三写合一，同事务）。
     *
     * <p>落库映射：run_plan_balance 更新（admitted+1 / remaining-1，原子防超额）
     * + admission_result 插入（UNIQUE(run_id, student_id) 兜底 R-L01）
     * + admission_log 插入（action=1，balance_after 为当时余额）。</p>
     *
     * @param cmd 录取命令
     * @throws StateWriteException 余额不足/余额行不存在/重复录取/运行不可写
     */
    void admit(AdmitCmd cmd);

    /**
     * 每次跳过调用（契约 S2：只写日志）。
     *
     * <p>落库映射：仅 admission_log（action=2，含当时余额与原因）；
     * 允许批量缓冲，finish 前 flush（S4）。不修改任何余额与结果。</p>
     *
     * @param cmd 跳过命令
     */
    void skip(SkipCmd cmd);

    /**
     * 第一批结束（一→三）结转（R-H02：剩余名额并入本校第三批统招，只结转一次）。
     *
     * <p>落库映射：transfer_log + run_plan_balance(to 计划
     * transferred_in 与 remaining 累加，R-H06)。
     * 幂等（S3/R-H08）：重复调用安全忽略，不加额、不中止。</p>
     */
    void transfer(TransferCmd cmd);

    /**
     * 第二批结束（按初中汇总后）结转（R-H03）。
     *
     * <p>落库映射：transfer_log + transfer_detail（按初中明细，汇总证据链）
     * + run_plan_balance(to 计划更新)。幂等同 transfer（S3/R-H08）。</p>
     */
    void transferBatch(TransferBatchCmd cmd);

    /**
     * 运行结束（契约 S6）。
     *
     * <p>先 flush 全部缓冲日志（S4）；随后执行数据一致性复核
     * （R-L04 名额守恒 / R-L02 不超额 / R-L05 汇总与明细一致），
     * 复核不过抛 StateWriteException；最后 run 状态迁移「完成」，
     * 此后该 run 输入只读（重复 finish / 完成后再写均被拒绝）。</p>
     *
     * @param runId   运行标识
     * @param summary 运行摘要（引擎内存态汇总，用于 R-L05 交叉校验）
     */
    void finish(Long runId, RunSummary summary);

    /**
     * 清空运行时内存态（演示库重置用）。
     *
     * <p>run 状态走内存缓存（runId → status）。演示库重置会删除运行记录并把
     * {@code simulation_run} 自增归 1，下一次运行会复用同一个 runId；若内存态不同步，
     * 新运行会命中上一版「已完成」的缓存状态而被 S6 只读封版拒绝
     * （"运行不可写（契约 S6 只读封版）：runId=…, status=2"）。</p>
     *
     * <p>因此重置数据库后必须调用本方法，把内存态与数据库对齐。</p>
     */
    void resetRuntimeState();
}
