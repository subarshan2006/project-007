package com.tutorflow;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point for the TutorFlow modular monolith backend.
 * Forces UTC at JVM startup so all persistence and log timestamps remain consistent across centres.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class TutorFlowApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(TutorFlowApplication.class, args);
    }
}
