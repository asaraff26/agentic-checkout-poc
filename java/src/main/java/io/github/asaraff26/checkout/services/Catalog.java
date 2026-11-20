package io.github.asaraff26.checkout.services;

import io.github.asaraff26.checkout.domain.CartLine;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A tiny synthetic catalog. */
public final class Catalog {
    public static final Map<String, CartLine> ITEMS = new LinkedHashMap<>();

    static {
        add("SKU-TEE", "T-shirt", 2_500);
        add("SKU-MUG", "Ceramic mug", 1_800, "fragile");
        add("SKU-LAPTOP", "Laptop", 129_900);
        add("SKU-CASE", "Laptop case", 3_900);
        add("SKU-CLEAN", "Screen cleaner", 900, "hazmat");
        add("SKU-PLAN", "Pro plan (monthly)", 1_999, "subscription");
        add("SKU-CABLE", "USB-C cable", 1_200);
        add("SKU-MOUSE", "Wireless mouse", 3_400);
    }

    private Catalog() {
    }

    public static CartLine get(String sku) {
        return ITEMS.get(sku);
    }

    private static void add(String sku, String name, long priceCents, String... tags) {
        ITEMS.put(sku, new CartLine(sku, name, priceCents, 1, List.of(tags)));
    }
}
