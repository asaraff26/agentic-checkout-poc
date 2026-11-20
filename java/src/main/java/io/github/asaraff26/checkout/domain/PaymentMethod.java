package io.github.asaraff26.checkout.domain;

/** Tokenized only. This POC never sees a card number. */
public record PaymentMethod(String token, String last4) {
}
