package io.github.asaraff26.checkout.domain;

import java.util.List;

/** Money is integer cents. Tags: "subscription", "fragile", "hazmat". */
public record CartLine(String sku, String name, long unitPriceCents, int quantity, List<String> tags) {

    public CartLine withQuantity(int newQuantity) {
        return new CartLine(sku, name, unitPriceCents, newQuantity, tags);
    }

    public long totalCents() {
        return unitPriceCents * quantity;
    }
}
