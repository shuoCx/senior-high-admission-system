package com.gzhu.admission.exception;

import com.gzhu.admission.common.ErrorCode;

/**
 * 业务异常：由 {@link GlobalExceptionHandler} 转成统一响应体。
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(String message) {
        this(ErrorCode.BAD_REQUEST, message);
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
