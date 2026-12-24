package com.example.webcast;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan("com.example.webcast.mapper")
@ConfigurationPropertiesScan
@EnableScheduling
public class WebcastApplication {

    public static void main(String[] args) {
        SpringApplication.run(WebcastApplication.class, args);
    }
}
