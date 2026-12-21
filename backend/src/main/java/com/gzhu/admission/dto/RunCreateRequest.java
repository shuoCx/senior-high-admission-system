package com.gzhu.admission.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 投档执行请求（契约 §6：POST /api/runs，请求体 {g1, delta, l}）。
 *
 * <p>梯度参数不在数据库表里，按 REST 契约由请求体传入；
 * 运行时原样存档到 {@code simulation_run.params_json}（R-J01），
 * 保证任意历史 run 的规则参数可追溯。</p>
 */
@Data
public class RunCreateRequest {

    /** 第一梯度线 G1（R-B02，须 ≥ L） */
    @NotNull(message = "第一梯度线 g1 不能为空")
    @Min(value = 0, message = "第一梯度线 g1 不能为负")
    @Max(value = 750, message = "第一梯度线 g1 不能超过 750")
    private Integer g1;

    /** 梯度间隔 Δ（R-B03，必须为正） */
    @NotNull(message = "梯度间隔 delta 不能为空")
    @Min(value = 1, message = "梯度间隔 delta 必须为正数")
    @Max(value = 750, message = "梯度间隔 delta 不能超过 750")
    private Integer delta;

    /** 全市公办高中最低控制线 L（R-B01） */
    @NotNull(message = "最低控制线 l 不能为空")
    @Min(value = 0, message = "最低控制线 l 不能为负")
    @Max(value = 750, message = "最低控制线 l 不能超过 750")
    private Integer l;

    /** 输入数据版本快照（R-J02）；不传按 1 存档 */
    private Integer dataVersion;
}
