package com.tomatolive.admin;

import com.tomatolive.auth.UserAccount;
import com.tomatolive.auth.UserRepository;
import com.tomatolive.common.Role;
import com.tomatolive.config.AppProperties;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class AdminBootstrap implements ApplicationRunner {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final AppProperties properties;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwords, AppProperties properties) {
        this.users = users;
        this.passwords = passwords;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        String password = properties.adminPassword();
        if (!properties.bootstrapAdmin() || password == null || password.length() < 12
                || users.findByEmailIgnoreCase(properties.adminEmail()).isPresent()) {
            return;
        }
        UserAccount admin = new UserAccount();
        admin.setId(UUID.randomUUID());
        admin.setEmail(properties.adminEmail().toLowerCase());
        admin.setName("Admin");
        admin.setRole(Role.ADMIN);
        admin.setPasswordHash(passwords.encode(password));
        admin.setCreatedAt(Instant.now());
        users.save(admin);
    }
}
