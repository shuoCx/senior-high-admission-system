package com.gzhu.admission.common;

import lombok.Data;

/**
 * 统一响应体：{code, message, data}。
 *
 * <p>契约（docs/contracts/api-contract.md 第 5 节）：
 * code=0 成功；4xx 参数错误；5xx 系统错误；1xxx 业务校验拒绝。</p>
 */
@Data
public class Result<T> {

    /** 0=成功；其余见 {@link ErrorCode} */
    private int code;

    /** 提示信息（成功时为 ok） */
    private String message;

    /** 业务数据 */
    private T data;

    public Result() {
    }

    public Result(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCode.SUCCESS, "ok", data);
    }

    public static Result<Void> ok() {
        return new Result<>(ErrorCode.SUCCESS, "ok", null);
    }

    public static <T> Result<T> fail(int code, String message) {
        return new Result<>(code, message, null);
    }
}
