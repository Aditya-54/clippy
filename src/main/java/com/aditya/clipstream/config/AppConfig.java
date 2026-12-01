package com.aditya.clipstream.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class AppConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * One virtual thread per pipeline/render task. Virtual threads are cheap to block,
     * which suits this workload: most time is spent waiting on FFmpeg and HTTP calls.
     * Actual parallelism is bounded by semaphores in the pipeline, not by pool size.
     */
    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService pipelineExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("ClipStream API")
                        .version("1.0.0")
                        .description("AI video clipping: upload long videos, get captioned 9:16 short clips.")
                        .contact(new Contact().name("Aditya Sharma").url("https://github.com/Aditya-54")))
                .components(new Components().addSecuritySchemes("bearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
