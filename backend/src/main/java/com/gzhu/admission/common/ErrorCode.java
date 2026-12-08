package com.gzhu.admission.common;

/**
 * 统一错误码（契约第 5 节：1xxx 起区分校验拒绝类型）。
 */
public final class ErrorCode {

    /** 成功 */
    public static final int SUCCESS = 0;

    /** 参数错误 */
    public static final int BAD_REQUEST = 400;

    /** 资源不存在 */
    public static final int NOT_FOUND = 404;

    /** 系统错误 */
    public static final int SYSTEM_ERROR = 500;

    /** 重复考生 */
    public static final int DUPLICATE_STUDENT = 1001;

    /** 非法分数 */
    public static final int ILLEGAL_SCORE = 1002;

    /** 重复志愿 */
    public static final int DUPLICATE_CHOICE = 1003;

    /** 无效计划 */
    public static final int INVALID_PLAN = 1004;

    /** 重复同分序号 */
    public static final int DUPLICATE_TIE_RANK = 1005;

    /** 资格不符 */
    public static final int QUALIFICATION_MISMATCH = 1006;

    /** 前批已录取 */
    public static final int EARLIER_BATCH_ADMITTED = 1007;

    /** 输入已被运行快照引用 */
    public static final int SNAPSHOT_LOCKED = 1008;

    private ErrorCode() {
    }
}
