package com.gzhu.admission.engine;

public class AdmissionEngine {
    public String execute(Object ctx) {
        System.out.println("引擎启动，接收数据...");
        new BatchRoundRunner().run();
        return "执行成功";
    }
}
