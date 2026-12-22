package com.gzhu.admission.dto;

import lombok.Data;

import java.util.Map;

/**
 * 演示库重置结果：清空了哪些表、各清了多少行。
 */
@Data
public class DemoResetResultDTO {

    /** 实际操作的数据库名（必须是演示库 admission_db） */
    private String dbName;

    /** 涉及的表数量 */
    private int tableCount;

    /** 删除的行数合计 */
    private int totalDeleted;

    /** 表名 -> 删除行数（按清空顺序） */
    private Map<String, Integer> deleted;

    public DemoResetResultDTO(String dbName, int tableCount, int totalDeleted, Map<String, Integer> deleted) {
        this.dbName = dbName;
        this.tableCount = tableCount;
        this.totalDeleted = totalDeleted;
        this.deleted = deleted;
    }
}
