package com.mentorship.restaurant.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A throwaway PostgreSQL for repository integration tests, the version compose and CI run.
 * {@code @ServiceConnection} points the datasource at it, overriding the local profile's, and
 * Flyway migrates it on start. As a bean it lives as long as the cached context, so every test
 * class importing this shares one container.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresContainerConfig {

  @Bean
  @ServiceConnection
  PostgreSQLContainer postgres() {
    return new PostgreSQLContainer("postgres:16");
  }
}
