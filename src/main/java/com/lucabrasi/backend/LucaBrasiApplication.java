package com.lucabrasi.backend;

import com.lucabrasi.backend.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class LucaBrasiApplication {

    public static void main(String[] args) {
        SpringApplication.run(LucaBrasiApplication.class, args);
    }
}
