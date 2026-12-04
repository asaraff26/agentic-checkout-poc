package io.github.asaraff26.checkout.domain;

/**
 * @param name     full name, e.g. "Priya Raman"
 * @param username account sign-in name, e.g. "praman"
 */
public record Customer(String id, String email, String name, String username, int orderCount, int accountAgeDays) {
}
