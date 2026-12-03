package io.github.asaraff26.checkout.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ShopStoresTest {

    @Test
    void memoryIsTheDefaultBackend() {
        assertEquals("memory", ShopStores.forBackend("memory", "t").backend());
    }

    @Test
    void unknownBackendIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ShopStores.forBackend("nope", "t"));
    }

    @Test
    void dynamodbWithoutTheAwsProfileSaysHowToBuild() {
        boolean awsBuild;
        try {
            Class.forName(ShopStores.DYNAMO_FACTORY);
            awsBuild = true;
        } catch (ClassNotFoundException err) {
            awsBuild = false;
        }
        assumeTrue(!awsBuild, "built with -Paws");
        IllegalStateException err = assertThrows(IllegalStateException.class, () -> ShopStores.forBackend("dynamodb", "t"));
        assertTrue(err.getMessage().contains("-Paws"));
    }

    @Test
    void cartLinesAreInCatalogOrder() {
        CartStore carts = new MemoryCartStore();
        CartStore.Cart cart = carts.getOrCreate(null);
        carts.setQuantity(cart, "SKU-PLAN", 1); // later in the catalog, added last
        carts.setQuantity(cart, "SKU-TEE", 3);
        assertEquals("[SKU-TEE, SKU-MUG, SKU-PLAN, SKU-CABLE]",
                cart.lines().stream().map(l -> l.sku()).toList().toString());
    }
}
