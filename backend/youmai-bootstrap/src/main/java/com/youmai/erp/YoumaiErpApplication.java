package com.youmai.erp;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.youmai.erp")
@MapperScan({"com.youmai.erp.**.mapper", "com.youmai.erp.common.audit"})
@EnableScheduling
public class YoumaiErpApplication {

    public static void main(String[] args) {
        SpringApplication.run(YoumaiErpApplication.class, args);
    }
}
