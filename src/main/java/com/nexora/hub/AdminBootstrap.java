package com.nexora.hub;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class AdminBootstrap implements CommandLineRunner {
    private final JdbcTemplate jdbc;
    private final String email;
    private final String password;

    AdminBootstrap(JdbcTemplate jdbc,
                   @Value("${app.admin-email:}") String email,
                   @Value("${app.admin-password:}") String password) {
        this.jdbc = jdbc;
        this.email = email.trim().toLowerCase();
        this.password = password;
    }

    @Override
    public void run(String... args) {
        if (email.isBlank() || password.length() < 12) {
            throw new IllegalStateException("Set ADMIN_EMAIL and an ADMIN_PASSWORD of at least 12 characters in .env.");
        }
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ? AND role = 'admin'", Integer.class, email);
        if (count != null && count == 0) {
            String hash = new BCryptPasswordEncoder(12).encode(password);
            jdbc.update("INSERT INTO users (email, full_name, password_hash, role) VALUES (?, ?, ?, 'admin')",
                    email, "NEXORA Administrator", hash);
        }
    }
}
