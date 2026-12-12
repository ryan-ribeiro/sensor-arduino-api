package com.github.ryanribeiro.sensor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.testcontainers.containers.PostgreSQLContainer;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@Tag("integration")
@SpringBootTest
class SensorApiApplicationTests {

	static final boolean useComposeDb = System.getenv("SPRING_DATASOURCE_URL") != null;
	static PostgreSQLContainer<?> postgres = null;

	static {
		if (!useComposeDb) {
			postgres = new PostgreSQLContainer<>("postgres:18")
					.withDatabaseName("postgres")
					.withUsername("postgres")
					.withPassword("123");
			postgres.start();
		}
	}

	@AfterAll
	static void teardown() {
		if (postgres != null) {
			try {
				if (postgres.isRunning()) {
					postgres.stop();
				}
			} catch (Exception ignored) {
			}
		}
	}

	// As chaves reais (app.pub/app.key) ficam fora do git, então o teste gera
	// um par RSA temporário e aponta jwt.public.key/jwt.private.key para ele.
	static final Path jwtKeyDir = generateJwtKeys();

	static Path generateJwtKeys() {
		try {
			KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
			kpg.initialize(2048);
			KeyPair kp = kpg.generateKeyPair();
			Path dir = Files.createTempDirectory("sensor-api-test-keys");
			Path pub = Files.write(dir.resolve("app.pub"), kp.getPublic().getEncoded());
			Path key = Files.write(dir.resolve("app.key"), kp.getPrivate().getEncoded());
			dir.toFile().deleteOnExit();
			pub.toFile().deleteOnExit();
			key.toFile().deleteOnExit();
			return dir;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("jwt.public.key", () -> jwtKeyDir.resolve("app.pub").toUri().toString());
		registry.add("jwt.private.key", () -> jwtKeyDir.resolve("app.key").toUri().toString());
		if (useComposeDb) {
			registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_URL", "jdbc:postgresql://db:5432/postgres"));
			registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"));
			registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "123"));
			registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
			registry.add("spring.jpa.hibernate.ddl-auto", () -> "update");
		} else {
			registry.add("spring.datasource.url", postgres::getJdbcUrl);
			registry.add("spring.datasource.username", postgres::getUsername);
			registry.add("spring.datasource.password", postgres::getPassword);
			registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
			registry.add("spring.jpa.hibernate.ddl-auto", () -> "update");
		}
	}

	@Test
	void contextLoads() {
	}

}
