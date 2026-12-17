package com.gzhu.admission.engine;

/**
 * 引擎输入校验异常（R-I01~R-I05）。
 *
 * <p>在投档开始前（{@code initBalances} 之前）抛出，抛出即中止整个 run，
 * 不启动投档（R-I06）。每个枚举对应一条校验规则。</p>
 */
public class EngineException extends RuntimeException {

    /** 对应 R-I01~R-I05 的五类输入非法 */
    public enum Code {
        /** R-I01 重复考生 */
        DUPLICATE_STUDENT,
        /** R-I02 非法分数 */
        INVALID_SCORE,
        /** R-I03 / R-D03 重复志愿（同考生同批次重复填报同一高中，或志愿序号重复） */
        DUPLICATE_CHOICE,
        /** R-I04 无效计划（志愿指向该批次不存在的计划；一批缺控制线；名额为负） */
        INVALID_PLAN,
        /** R-I05 重复同分序号 */
        DUPLICATE_TIE_RANK
    }

    private final Code code;

    public EngineException(Code code, String message) {
        super("[" + code + "] " + message);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}
