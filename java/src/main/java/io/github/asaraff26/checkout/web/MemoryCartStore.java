package io.github.asaraff26.checkout.web;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Carts in a map in this process; lost on restart. */
public final class MemoryCartStore implements CartStore {
    private final Map<String, Cart> carts = new ConcurrentHashMap<>();

    @Override
    public Cart getOrCreate(String cartId) {
        if (cartId != null && carts.containsKey(cartId)) {
            return carts.get(cartId);
        }
        Cart cart = new Cart(CartStore.newCartId(), STARTER_CART, 0);
        carts.put(cart.id, cart);
        return cart;
    }

    @Override
    public Cart setQuantity(Cart cart, String sku, int quantity) {
        CartStore.checkQuantity(sku, quantity);
        synchronized (cart) {
            if (quantity == 0) {
                cart.quantities.remove(sku);
            } else {
                cart.quantities.put(sku, quantity);
            }
            cart.version++;
        }
        return cart;
    }

    @Override
    public Cart clear(Cart cart) {
        synchronized (cart) {
            cart.quantities.clear();
            cart.version++;
        }
        return cart;
    }
}
