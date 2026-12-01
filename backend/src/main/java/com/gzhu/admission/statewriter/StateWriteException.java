package com.gzhu.admission.statewriter;

/**
 * StateWriter 落库失败的唯一异常（契约 §2：全部方法失败时仅抛本异常）。
 *
 * <p>失败语义（契约 S5）：抛出后引擎立即中止整个 run，置失败状态，
 * 不做降级、不做重试——宁停勿错（R-J03 一致性保证）。</p>
 *
 * <p>继承 RuntimeException：Spring 事务默认对运行时异常回滚，
 * 保证 admit 三写合一等事务整体回滚。</p>
 */
public class StateWriteException extends RuntimeException {

    public StateWriteException(String message) {
        super(message);
    }

    public StateWriteException(String message, Throwable cause) {
        super(message, cause);
    }
}
