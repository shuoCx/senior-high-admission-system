package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 演示数据包中的一个文件（用于 GET /api/demo/suite 展示清单）。
 */
@Data
public class DemoSuiteFileDTO {

    /** 实体键：schools-junior / schools-high / students / qualifications / plans / choices */
    private String entity;

    /** 文件名，如 junior-schools.xlsx */
    private String fileName;

    /** 中文名称，如「初中学校」 */
    private String label;

    /** 在导入顺序中的序号（从 1 开始） */
    private Integer order;

    public DemoSuiteFileDTO() {
    }

    public DemoSuiteFileDTO(String entity, String fileName, String label, Integer order) {
        this.entity = entity;
        this.fileName = fileName;
        this.label = label;
        this.order = order;
    }
}
