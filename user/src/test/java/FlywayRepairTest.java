import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class FlywayRepairTest {
    @Test
    void repairFlywayHistory() {
        Flyway.configure()
                .dataSource(
                        System.getenv().getOrDefault(
                                "DB_URL", "jdbc:postgresql://localhost:5432/vsnt_users"),
                        System.getenv().getOrDefault("DB_USERNAME", "postgres"),
                        System.getenv().getOrDefault("DB_PASSWORD", "password"))
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .repair();
    }
}