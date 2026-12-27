package com.lxr.gdap;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * GDAP platform Spring Boot application entry point.
 */
@SpringBootApplication(exclude = {UserDetailsServiceAutoConfiguration.class})
@EnableAsync
@MapperScan("com.lxr.gdap.module.*.mapper")
public class GdapApplication {

    /**
     * Start the GDAP backend service.
     */
    public static void main(String[] args) {
        SpringApplication.run(GdapApplication.class, args);
    }
}
