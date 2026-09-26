package com.example.aimatch;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan("com.example.aimatch.mapper")
@EnableScheduling
public class AiMatchApplication {
    public static void main(String[] args) {
        SpringApplication.run(AiMatchApplication.class, args);
    }
}
