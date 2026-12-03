package io.github.asaraff26.checkout.web;

import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.services.Catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Where the local shop keeps carts. See design/LOCAL_SHOP.md. {@link MemoryCartStore} is the default; the
 * DynamoDB version (for the AWS Emulator) is built only with {@code -Paws}.
 */
public interface CartStore {

    /** A new cart starts with a few items so the page has something to show. */
    Map<String, Integer> STARTER_CART = Map.of("SKU-TEE", 2, "SKU-MUG", 1, "SKU-CABLE", 1);

    Cart getOrCreate(String cartId);

    Cart setQuantity(Cart cart, String sku, int quantity);

    Cart clear(Cart cart);

    static String newCartId() {
        return "cart_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    static void checkQuantity(String sku, int quantity) {
        if (sku == null || Catalog.get(sku) == null) {
            throw new IllegalArgumentException("unknown sku: " + sku);
        }
        if (quantity < 0) {
            throw new IllegalArgumentException("quantity must be 0 or more");
        }
    }

    /** SKU to quantity, plus a version bumped on every change. */
    final class Cart {
        public final String id;
        public final Map<String, Integer> quantities;
        public int version;

        public Cart(String id, Map<String, Integer> quantities, int version) {
            this.id = id;
            this.quantities = new LinkedHashMap<>(quantities);
            this.version = version;
        }

        /** In catalog order, so every store shows the same cart the same way. */
        public synchronized List<CartLine> lines() {
            List<CartLine> lines = new ArrayList<>();
            for (CartLine item : Catalog.ITEMS.values()) {
                Integer qty = quantities.get(item.sku());
                if (qty != null) {
                    lines.add(item.withQuantity(qty));
                }
            }
            return lines;
        }

        public synchronized Map<String, Object> view() {
            List<Object> rows = new ArrayList<>();
            long subtotal = 0;
            for (CartLine line : lines()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sku", line.sku());
                row.put("name", line.name());
                row.put("unit_price_cents", line.unitPriceCents());
                row.put("quantity", line.quantity());
                row.put("line_total_cents", line.totalCents());
                rows.add(row);
                subtotal += line.totalCents();
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("cart_id", id);
            view.put("version", version);
            view.put("lines", rows);
            view.put("subtotal_cents", subtotal);
            return view;
        }

        /** Replace the contents with what a store just saved. */
        public synchronized void replaceWith(Map<String, Integer> newQuantities, int newVersion) {
            quantities.clear();
            quantities.putAll(newQuantities);
            version = newVersion;
        }
    }
}
