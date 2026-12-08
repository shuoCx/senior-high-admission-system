package com.gzhu.admission;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 中考招生录取模拟系统 —— 后端启动类。
 *
 * <p>数据层已启用：entity + mapper（13 张表）由 C 交付，
 * 本类通过 @MapperScan 装载 com.gzhu.admission.mapper 包下的 Mapper 接口。</p>
 */
@SpringBootApplication
@MapperScan("com.gzhu.admission.mapper")
public class AdmissionApplication {

    public static void main(String[] args) {
        SpringApplication.run(AdmissionApplication.class, args);
    }
}