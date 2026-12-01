package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 模拟运行。
 *
 * <p>对应表 simulation_run。params_json 随 run 存档 G1/Delta/L，
 * 保证任意历史 run 的规则参数可追溯（R-J01）；data_version 为输入数据
 * 版本快照，已完成运行的输入不得静默修改（R-J02）；status：
 * 1=进行中 2=完成 3=失败。</p>
 */
@Data
@TableName("simulation_run")
public class SimulationRun {

    /** 运行标识 */
    @TableId(value = "run_id", type = IdType.AUTO)
    private Long runId;

    /** 运行编号（业务可读） */
    private String runNo;

    /** 规则参数 G1 / Delta / L（JSON） */
    private String paramsJson;

    /** 输入数据版本快照（R-J02） */
    private Integer dataVersion;

    /** 1=进行中 2=完成 3=失败 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createdAt;
}
