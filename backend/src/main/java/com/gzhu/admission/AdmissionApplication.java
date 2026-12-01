package com.gzhu.admission;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 中考招生录取模拟系统 —— 后端启动类。
 *
 * <p>当前为基础框架阶段，仅提供健康检查接口用于验证前后端连通性。
 * 业务模块（学校、学生、志愿、计划、录取）由小组成员按协商后的规范补充。</p>
 *
 * <p>【2026-12-01 C 更新】数据层已就绪：entity + mapper（13 张表）。
 * 启用数据库时放开下方 @MapperScan，并同步删除 application.yml 中的
 * spring.autoconfigure.exclude 两行（见 application-dev.yml 内启用三步）。</p>
 */
@SpringBootApplication
//@MapperScan("com.gzhu.admission.mapper")  // 启用数据库时放开此行
public class AdmissionApplication {

    public static void main(String[] args) {
        SpringApplication.run(AdmissionApplication.class, args);
    }
}