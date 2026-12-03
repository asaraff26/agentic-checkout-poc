package io.github.asaraff26.checkout.web;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the order view the shop returns, as JSON, by order ID and by idempotency key. See design/LOCAL_SHOP.md.
 * Storing the JSON text means no JSON parser is needed to read an order back.
 */
public interface OrderStore {

    void save(String orderId, String idempotencyKey, String viewJson);

    /** @return the order view JSON, or null */
    String get(String orderId);

    /** @return the order view JSON, or null */
    String findByKey(String idempotencyKey);

    /** Orders in maps in this process; lost on restart. */
    final class Memory implements OrderStore {
        private final Map<String, String> byId = new ConcurrentHashMap<>();
        private final Map<String, String> byKey = new ConcurrentHashMap<>();

        @Override
        public void save(String orderId, String idempotencyKey, String viewJson) {
            byId.put(orderId, viewJson);
            byKey.put(idempotencyKey, orderId);
        }

        @Override
        public String get(String orderId) {
            return byId.get(orderId);
        }

        @Override
        public String findByKey(String idempotencyKey) {
            String orderId = byKey.get(idempotencyKey);
            return orderId == null ? null : byId.get(orderId);
        }
    }
}
