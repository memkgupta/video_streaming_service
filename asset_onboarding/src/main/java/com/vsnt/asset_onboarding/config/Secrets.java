package com.vsnt.asset_onboarding.config;

public class Secrets {
    public static final String AWS_ACCESS_KEY_ID = System.getenv("AWS_ACCESS_KEY_ID");
    public static final String AWS_SECRET_KEY = System.getenv("AWS_SECRET_ACCESS_KEY");
    public static final String AWS_BUCKET_NAME = System.getenv("AWS_BUCKET_NAME");
    public static final String CLOUDFRONT_KEY_PAIR_ID =
            System.getenv("CLOUDFRONT_KEY_PAIR_ID");
    public static final String PRIVATE_KEY_PATH =
            System.getenv("PRIVATE_KEY_PATH");
    public static final String CDN_RESOURCE_URL =
            System.getenv("CDN_BASE_URL");

    public static final String AWS_SECURE_BUCKET =
    getEnvOrDefault("AWS_TRANSCODED_BUCKET", System.getenv("AWS_SECURE_BUCKET"));
    public static final String KAFKA_BOOTSTRAP_SERVERS =
            getEnvOrDefault("KAFKA_BOOTSTRAP_SERVERS", "localhost:9092");

    /**
     * Docker Compose sets KAFKA_BOOTSTRAP_SERVERS=kafka:29092 (internal listener),
     * so containers use the service name. When running locally from an IDE the
     * variable is normally unset, so fall back to the broker exposed on the host
     * (docker-compose maps Kafka's external listener to localhost:9092).
     */
    private static String getEnvOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return (value == null || value.isBlank()) ? defaultValue : value;
    }
}
