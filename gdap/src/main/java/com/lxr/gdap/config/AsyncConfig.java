package com.lxr.gdap.config;

import com.lxr.gdap.common.constant.CommonConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Asynchronous thread pool configuration for audit logging and notifications.
 */
@Configuration
public class AsyncConfig {

    /**
     * Configure bounded task executor with explicit pool sizing, queue capacity, and graceful shutdown.
     */
    @Bean(name = CommonConstants.ASYNC_EXECUTOR_NAME)
    public Executor gdapAsyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(CommonConstants.ASYNC_CORE_POOL_SIZE);
        executor.setMaxPoolSize(CommonConstants.ASYNC_MAX_POOL_SIZE);
        executor.setQueueCapacity(CommonConstants.ASYNC_QUEUE_CAPACITY);
        executor.setKeepAliveSeconds(CommonConstants.ASYNC_KEEP_ALIVE_SECONDS);
        executor.setThreadNamePrefix(CommonConstants.ASYNC_THREAD_NAME_PREFIX);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(CommonConstants.ASYNC_AWAIT_TERMINATION_SECONDS);
        executor.initialize();
        return executor;
    }
}
