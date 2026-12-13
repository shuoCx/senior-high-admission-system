package com.gzhu.admission.engine;

public class BatchRoundRunner {
    public void run() {
        System.out.println("开始跑第一批（自招）...");
        System.out.println("开始跑第二、三、四批...");
        new LadderEngine().process();
    }
}
