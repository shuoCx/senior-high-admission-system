package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 运行规则参数（G1 / Δ / L），随 run 存档于 simulation_run.params_json（R-J01）。
 */
@Data
public class RunParamsDTO {

    /** 第一梯度线 G1 */
    private Integer g1;

    /** 梯度间隔 Δ */
    private Integer delta;

    /** 全市公办高中最低控制线 L */
    private Integer l;
}
