package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 「一键导入演示数据」请求体。
 * <p>对应 POST /api/demo/suite/import。</p>
 */
@Data
public class DemoSuiteImportRequest {

    /** 数据包套件：A=基线套件，B=对照套件 */
    private String set = "A";

    /** 导入前是否先清空演示数据（清 13 张表 + 自增归 1）；默认 true */
    private Boolean reset = Boolean.TRUE;

    /** 导入完成后是否立即跑一次投档；默认 false */
    private Boolean run = Boolean.FALSE;

    /** 第一梯度线 G1（跑一次时生效） */
    private Integer g1 = 712;

    /** 梯度间隔 Δ（跑一次时生效） */
    private Integer delta = 40;

    /** 最低控制线 L（跑一次时生效） */
    private Integer l = 492;
}
