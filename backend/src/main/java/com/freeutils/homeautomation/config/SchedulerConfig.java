package com.freeutils.homeautomation.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables Spring's scheduled-task infrastructure for the scheduler execution
 * engine ({@code SchedulerExecutionService.scheduledPoll}).
 */
@Configuration
@EnableScheduling
public class SchedulerConfig {
}
