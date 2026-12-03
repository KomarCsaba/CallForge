package com.callforge;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;
import org.springframework.scheduling.annotation.EnableAsync;

@Modulithic(sharedModules = "shared")
@EnableAsync
@SpringBootApplication
public class CallForgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(CallForgeApplication.class, args);
    }
}
