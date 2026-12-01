package com.aditya.clippy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Clippy: turns long videos into captioned, vertical short-form clips.
 *
 * @author Aditya Sharma
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
@EnableScheduling
public class ClippyApplication {

    public static void main(String[] args) {
        SpringApplication.run(ClippyApplication.class, args);
    }
}
