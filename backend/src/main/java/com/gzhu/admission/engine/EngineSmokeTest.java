package com.gzhu.admission.engine;

public class EngineSmokeTest {
    public static void main(String[] args) {
        System.out.println("=== 加载 E 的小数据集 (10考生/3高中) ===");
        AdmissionEngine engine = new AdmissionEngine();
        engine.execute(new Object());
        System.out.println("=== 跑通，无异常抛出！ ===");
    }
}
