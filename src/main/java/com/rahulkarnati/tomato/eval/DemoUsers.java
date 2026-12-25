package com.rahulkarnati.tomato.eval;

import com.rahulkarnati.tomato.auth.Role;
import com.rahulkarnati.tomato.auth.UserRepository;
import com.rahulkarnati.tomato.auth.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DemoUsers implements CommandLineRunner {
    private final UserRepository repo;
    private final UserService users;
    private final PasswordEncoder encoder;

    @Override
    @Transactional
    public void run(String... args) {
        if (repo.findByEmail("customer@tomato.test").isPresent()) return;
        String hash = encoder.encode("Tomato@123");
        users.createUser("Demo Customer", "customer@tomato.test", hash, Role.CUSTOMER);
        users.createUser("Demo Admin", "admin@tomato.test", hash, Role.ADMIN);
        users.createRestaurant("Demo Restaurant", "restaurant@tomato.test", hash, 17.44, 78.39);
        users.createRider("Demo Rider", "rider@tomato.test", hash, 2);
    }
}
