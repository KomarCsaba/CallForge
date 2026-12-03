package com.callforge;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@Modulithic(sharedModules = "shared")
@EnableAsync
@EnableScheduling
@SpringBootApplication
public class CallForgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(CallForgeApplication.class, args);
    }
}
