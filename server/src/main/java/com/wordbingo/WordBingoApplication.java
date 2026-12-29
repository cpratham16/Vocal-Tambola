package com.wordbingo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableAsync
@EnableScheduling
public class WordBingoApplication {
    public static void main(String[] args) {
        SpringApplication.run(WordBingoApplication.class, args);
    }
}
