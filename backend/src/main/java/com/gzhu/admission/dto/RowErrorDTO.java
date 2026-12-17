package com.gzhu.admission.dto;

import lombok.Data;

/**
 * Excel 导入的单条行级错误明细。
 */
@Data
public class RowErrorDTO {

    /** 业务错误码（1001~1005；格式类错误为 400） */
    private int code;

    /** Excel 行号（从 1 开始，含表头行） */
    private int row;

    /** 出错的列名（表头名） */
    private String field;

    /** 错误说明 */
    private String message;

    public RowErrorDTO() {
    }

    public RowErrorDTO(int row, String field, String message) {
        this(400, row, field, message);
    }

    public RowErrorDTO(int code, int row, String field, String message) {
        this.code = code;
        this.row = row;
        this.field = field;
        this.message = message;
    }
}
