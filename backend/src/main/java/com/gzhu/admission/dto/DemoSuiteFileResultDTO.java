package com.gzhu.admission.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 「一键导入演示数据」中单个文件的导入结果。
 */
@Data
public class DemoSuiteFileResultDTO {

    /** 实体键 */
    private String entity;

    /** 文件名 */
    private String fileName;

    /** 中文名称 */
    private String label;

    /** 导入顺序序号（从 1 开始） */
    private Integer order;

    /** 是否导入成功（任一错误即 false，整批回滚） */
    private Boolean ok = Boolean.FALSE;

    /** 成功落库行数（存在任何错误时为 0） */
    private Integer successCount = 0;

    /** 错误条数 */
    private Integer errorCount = 0;

    /** 错误明细 */
    private List<RowErrorDTO> errors = new ArrayList<>();

    /** 结果说明：导入成功 / 校验未通过，整批未写入 / 文件不存在 / 文件读取失败 */
    private String message;
}
