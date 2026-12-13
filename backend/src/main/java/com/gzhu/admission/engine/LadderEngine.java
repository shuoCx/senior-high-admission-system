package com.gzhu.admission.engine;

public class LadderEngine {
    public void process() {
        System.out.println("执行 LadderEngine：批次 asc -> 梯度 desc -> 志愿 asc -> 总分 desc -> 同分 asc");
        new AdmitOrSkip().admit("模拟考生");
    }
}
