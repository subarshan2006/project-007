package com.tutorflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Controls single-centre deployment enforcement so public multi-centre self-signup
 * can be retired once the tuition centre workspace exists.
 */
@ConfigurationProperties(prefix = "tutorflow.single-centre")
public record SingleCentreProperties(boolean enabled) {
}
