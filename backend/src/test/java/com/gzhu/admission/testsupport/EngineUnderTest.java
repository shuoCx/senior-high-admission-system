package com.gzhu.admission.testsupport;

/**
 * 被测引擎的最小契约（F 用它对 B 的引擎做 JUnit 直测）。
 *
 * <p>为什么单独定义而不是直接 {@code new Engine()}：引擎的类名与方法签名由 B 决定
 * （空包 {@code com.gzhu.admission.algorithm} 里目前还没有类），F 的 12 场景用例
 * 不能绑死在一个还不存在的签名上。B 只需写一个 10 行的适配器实现本接口，F 的
 * 全部场景用例即可直接跑；F 自己也用一个纯内存的 {@link FakeEngine} 实现它，
 * 用来验证测试基建本身是对的（见 {@code SystemInvariantsTest}）。</p>
 *
 * <pre>{@code
 * // B 在引擎就绪后提供（示意）
 * public final class RealEngineAdapter implements EngineUnderTest {
 *     private final AdmissionEngine engine = new AdmissionEngine();
 *     @Override
 *     public void run(long runId, ScenarioCatalog catalog, InMemoryStateWriter writer) {
 *         // 把 ScenarioCatalog 转成引擎入参 DTO，调用引擎，引擎内部只调 StateWriter
 *     }
 * }
 * }</pre>
 */
@FunctionalInterface
public interface EngineUnderTest {

    /**
     * 执行一次完整模拟（等价于一次「一键投档」）。
     *
     * <p>调用约定：{@code writer} 已初始化余额（{@link InMemoryStateWriter#seeded}），
     * 引擎只允许通过 StateWriter 的六个方法写状态；结束时必须调用
     * {@code writer.finish(runId, summary)}（契约 S6），否则只读封版类断言会失败。</p>
     *
     * @param runId   运行标识（日志与幂等键的一部分）
     * @param catalog 场景输入
     * @param writer  状态写入出口（内存替身或落库实现）
     */
    void run(long runId, ScenarioCatalog catalog, InMemoryStateWriter writer);
}
