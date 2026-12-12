package com.vsnt.config;

public class Secrets {
    public static final String RABBITMQ_HOST = System.getenv("RABBITMQ_HOST");
    public static final String RABBITMQ_PORT = System.getenv("RABBITMQ_PORT");
    public static final String RABBITMQ_USER = System.getenv("RABBITMQ_USERNAME");
    public static final String RABBITMQ_PASS = System.getenv("RABBITMQ_PASSWORD");
    public static final String RABBITMQ_QUEUE = System.getenv("RABBITMQ_QUEUE");

    public static final Integer MAX_CONCURRENT_JOBS = getPositiveInt("MAX_CONCURRENT_JOBS", 1);

    private static int getPositiveInt(String name, int defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) {
                throw new IllegalArgumentException(name + " must be greater than zero");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be a positive integer: " + value, e);
        }
    }
}
