package com.rahulkarnati.tomato.auth;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor   // builds the constructor for final fields
public class UserService {
    private final EntityManager entityManager;

    @Transactional
    public User createUser(String name, String email, String passwordHash, Role role) {
        User user = new User(name, email, passwordHash, role);
        entityManager.persist(user);
        return user;
    }

    @Transactional
    public User createRestaurant(String name, String email, String passwordHash, double lat, double lng) {
        User user = createUser(name, email, passwordHash, Role.RESTAURANT);
        entityManager.persist(new Restaurant(user.getId(), lat, lng));
        return user;
    }

    @Transactional
    public User createRider(String name, String email, String passwordHash, int capacity) {
        User user = createUser(name, email, passwordHash, Role.RIDER);
        entityManager.persist(new Rider(user.getId(), capacity));
        return user;
    }
}