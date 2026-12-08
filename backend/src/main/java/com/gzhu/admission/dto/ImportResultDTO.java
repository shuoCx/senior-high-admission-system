package com.gzhu.admission.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Excel 导入结果：通过行数 + 错误明细（一次性返回全部错误）。
 */
@Data
public class ImportResultDTO {

    /** 校验通过的数据行数（不落库） */
    private int successCount;

    /** 错误条数（同一行可有多条） */
    private int errorCount;

    /** 错误明细 */
    private List<RowErrorDTO> errors = new ArrayList<>();
}
