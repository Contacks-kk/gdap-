package com.lxr.gdap.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * Validate critical datasource configuration at startup so missing credentials are surfaced immediately.
 */
@Slf4j
@Component
public class StartupConfigValidator implements ApplicationRunner {

    private static final String PROP_DATASOURCE_URL = "spring.datasource.url";
    private static final String PROP_DATASOURCE_PASSWORD = "spring.datasource.password";
    private static final String EMBEDDED_H2_PREFIX = "jdbc:h2:";
    private static final String EMBEDDED_SQLITE_PREFIX = "jdbc:sqlite:";
    private static final String DEFAULT_PROFILE_LABEL = "default";

    private final Environment environment;

    /**
     * Construct startup configuration validator with the active Spring environment.
     */
    public StartupConfigValidator(Environment environment) {
        this.environment = environment;
    }

    /**
     * Inspect datasource password configuration after application startup and emit clear remediation guidance when blank.
     */
    @Override
    public void run(ApplicationArguments args) {
        String datasourceUrl = environment.getProperty(PROP_DATASOURCE_URL);
        if (!requiresPasswordCheck(datasourceUrl)) {
            return;
        }

        // Emit explicit remediation guidance when datasource password is empty to prevent silent boot failures
        String datasourcePassword = environment.getProperty(PROP_DATASOURCE_PASSWORD);
        if (!StringUtils.hasText(datasourcePassword)) {
            String activeProfiles = resolveActiveProfiles();
            log.error(
                    "Datasource password (spring.datasource.password) is empty under active profile(s) [{}]. "
                            + "Database requests (e.g. /api/auth/login) will fail PostgreSQL SCRAM authentication. "
                            + "Fix: copy gdap/src/main/resources/application-local.yaml.example to "
                            + "gdap/src/main/resources/application-local.yaml (already gitignored), configure "
                            + "spring.datasource.password (and optional fixed gdap.jwt.secret), and activate the "
                            + "'local' profile (SPRING_PROFILES_ACTIVE=local or -Dspring.profiles.active=local); "
                            + "or provide environment variable DB_PASSWORD for the current profile.",
                    activeProfiles
            );
        }
    }

    /**
     * Determine whether the configured JDBC URL targets an external database that expects credentials.
     */
    private boolean requiresPasswordCheck(String datasourceUrl) {
        if (!StringUtils.hasText(datasourceUrl)) {
            return false;
        }

        // Skip embedded local test databases that do not require passwords
        String normalized = datasourceUrl.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith(EMBEDDED_H2_PREFIX) || normalized.startsWith(EMBEDDED_SQLITE_PREFIX)) {
            return false;
        }
        return true;
    }

    /**
     * Format active Spring profiles into a readable comma-separated label.
     */
    private String resolveActiveProfiles() {
        String[] profiles = environment.getActiveProfiles();
        if (profiles.length == 0) {
            return DEFAULT_PROFILE_LABEL;
        }
        return String.join(",", profiles);
    }
}
