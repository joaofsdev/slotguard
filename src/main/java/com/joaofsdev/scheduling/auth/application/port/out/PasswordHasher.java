package com.joaofsdev.scheduling.auth.application.port.out;

/** One-way, slow, salted password hashing (BCrypt in the adapter). */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hash);
}
