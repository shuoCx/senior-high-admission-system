package com.gzhu.admission.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 「一键导入演示数据」整体结果。
 */
@Data
public class DemoSuiteImportResultDTO {

    /** 套件：A / B */
    private String set;

    /** 数据包目录（绝对路径） */
    private String dir;

    /** 重置结果（未请求重置时为 null） */
    private DemoResetResultDTO reset;

    /** 每个文件的导入结果（按导入顺序） */
    private List<DemoSuiteFileResultDTO> files = new ArrayList<>();

    /** 累计落库行数 */
    private int totalSuccess;

    /** 累计错误条数 */
    private int totalErrors;

    /** 是否全部完成（所有文件导入成功；若请求跑一次，还要求运行成功） */
    private boolean completed;

    /** 总体说明 */
    private String message;

    /** 跑一次投档的结果（未请求时为 null） */
    private RunExecuteDTO run;
}
