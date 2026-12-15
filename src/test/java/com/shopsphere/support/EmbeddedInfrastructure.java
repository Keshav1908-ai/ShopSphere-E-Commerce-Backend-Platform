package com.shopsphere.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import redis.embedded.RedisServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;

/**
 * Starts a real PostgreSQL server (zonky embedded binaries) and a real redis-server binary
 * once per JVM, on free ports. No Docker and no locally installed services are needed.
 */
public final class EmbeddedInfrastructure {

    private static EmbeddedPostgres postgres;
    private static RedisServer redis;
    private static int redisPort;

    private EmbeddedInfrastructure() {
    }

    public static synchronized void start() {
        if (postgres != null) {
            return;
        }
        try {
            postgres = EmbeddedPostgres.builder().start();
            redisPort = freePort();
            redis = new RedisServer(redisPort);
            redis.start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start embedded infrastructure", e);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                redis.stop();
            } catch (IOException ignored) {
                // JVM is exiting
            }
            try {
                postgres.close();
            } catch (IOException ignored) {
                // JVM is exiting
            }
        }));
    }

    public static String jdbcUrl() {
        return postgres.getJdbcUrl("postgres", "postgres");
    }

    public static int redisPort() {
        return redisPort;
    }

    public static synchronized void stopRedis() throws IOException {
        redis.stop();
    }

    public static synchronized void startRedis() throws IOException {
        redis = new RedisServer(redisPort);
        redis.start();
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }
}
