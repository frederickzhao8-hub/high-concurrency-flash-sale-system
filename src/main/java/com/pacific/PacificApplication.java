package com.pacific;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 启动类
 *
 * @author CHEN
 * @date 2022/10/07
 */
@MapperScan("com.pacific.mapper")
@SpringBootApplication
public class PacificApplication {

    public static void main(String[] args) {
        SpringApplication.run(PacificApplication.class, args);
    }

}
