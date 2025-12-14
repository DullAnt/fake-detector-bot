package com.fakedetector;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class FakeDetectorApplication {
    
    public static void main(String[] args) {
        SpringApplication.run(FakeDetectorApplication.class, args);
    }
}
