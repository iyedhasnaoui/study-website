package com.studywebsite.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class VerificationMailConfig {
    @Bean("verificationMailExecutor")
    public ThreadPoolTaskExecutor verificationMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("verification-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }
}
