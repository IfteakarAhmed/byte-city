package com.goldenhour;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class GoldenHourApplication {
    public static void main(String[] args) {
        SpringApplication.run(GoldenHourApplication.class, args);
    }
}
