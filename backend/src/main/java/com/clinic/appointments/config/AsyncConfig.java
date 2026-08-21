package com.clinic.appointments.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.aop.interceptor.SimpleAsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;

import java.util.concurrent.Executor;

/**
 * Async execution for the after-commit LLM work.
 *
 * <p>Backed by virtual threads. The work here is almost entirely waiting on a
 * network round trip, which is exactly what virtual threads are for: a slow
 * model call parks its carrier instead of holding a platform thread, so a
 * temporarily unresponsive provider cannot exhaust a fixed pool and stall
 * every other background task.
 */
@Slf4j
@Configuration
@EnableAsync
public class AsyncConfig implements AsyncConfigurer {

    @Override
    @Bean(name = "applicationTaskExecutor")
    public Executor getAsyncExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("clinic-async-");
        executor.setVirtualThreads(true);
        // A ceiling even so: unbounded concurrency against a rate-limited API
        // just converts one kind of failure into another.
        executor.setConcurrencyLimit(32);
        return executor;
    }

    /**
     * An @Async void method has no caller to throw back to, so without this the
     * exception disappears entirely.
     */
    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (throwable, method, params) -> {
            log.error("Uncaught exception in async method {}", method.getName(), throwable);
            new SimpleAsyncUncaughtExceptionHandler().handleUncaughtException(throwable, method, params);
        };
    }
}
