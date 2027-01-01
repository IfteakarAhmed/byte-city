package com.goldenhour.portal;

import java.util.Arrays;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Seeds the admin and approved BCB and NEON portal users from environment variables on startup. */
@Component
class UserSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(UserSeeder.class);

    private final JdbcClient db;
    private final PortalProperties props;

    UserSeeder(JdbcClient db, PortalProperties props) {
        this.db = db;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed(props.admin(), "ADMIN", null, "City Banking Office Admin");
        seed(props.bcb(), "BANK", "BCB", "Byte City Bank Officer");
        seed(props.neon(), "BANK", "NEON", "Neon Bank Officer");
    }

    private void seed(PortalProperties.Seed seed, String role, String bank, String defaultName) {
        if (seed == null || !seed.configured()) {
            return;
        }
        String email = seed.email().trim().toLowerCase(Locale.ROOT);
        String name = seed.name() != null && !seed.name().isBlank() ? seed.name().trim() : defaultName;
        int inserted = db.sql("""
                        INSERT INTO users (run_key, role, bank, name, email, password_hash, status)
                        VALUES ('', ?, ?, ?, ?, ?, 'APPROVED')
                        ON CONFLICT (email) DO NOTHING""")
                .params(Arrays.asList(role, bank, name, email, Passwords.hash(seed.password())))
                .update();
        if (inserted == 1) {
            log.info("seeded portal user role={} bank={}", role, bank == null ? "ADMIN" : bank);
        }
    }
}
