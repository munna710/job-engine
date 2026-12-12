package com.jobengine.job_engine.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI jobEngineOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Distributed Job Scheduling and Execution Engine")
                .version("v1")
                .description("""
                        Submit jobs for immediate or delayed execution, with priorities, automatic \
                        retries with exponential backoff, a dead-letter state, and monitoring \
                        endpoints. Delivery is at-least-once, so job handlers must be idempotent."""));
    }
}