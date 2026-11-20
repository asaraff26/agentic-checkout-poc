package io.github.asaraff26.checkout.domain;

public record Customer(String id, String email, int orderCount, int accountAgeDays) {
}
