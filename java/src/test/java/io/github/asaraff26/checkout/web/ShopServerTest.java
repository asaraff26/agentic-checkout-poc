package io.github.asaraff26.checkout.web;

import io.github.asaraff26.checkout.CheckoutOrchestrator;
import io.github.asaraff26.checkout.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Local shop: cart page into the checkout flow (design/LOCAL_SHOP.md). Same cases as the Python tests. */
class ShopServerTest {
    private static final String FORM = "email=a%40example.com&line1=1+Main+St&city=Naperville&region=IL"
            + "&postal_code=60540&ip_country=US&card=";

    private ShopServer shop;
    private HttpClient http;
    private String base;

    @BeforeEach
    void start() throws Exception {
        shop = new ShopServer(new CheckoutOrchestrator(Settings.defaults()));
        base = "http://127.0.0.1:" + shop.start(0);
        http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    @AfterEach
    void stop() {
        shop.stop();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String form, String key) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form));
        if (key != null) {
            req.header("Idempotency-Key", key);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void pageAndHealth() throws Exception {
        assertTrue(get("/").body().contains("Local shop"));
        assertTrue(get("/health").body().contains("\"implementation\":\"java\""));
    }

    @Test
    void newCartIsSeededAndKeptByCookie() throws Exception {
        String first = get("/api/cart").body();
        assertTrue(first.contains("SKU-TEE") && first.contains("SKU-MUG") && first.contains("SKU-CABLE"));
        assertTrue(first.contains("\"subtotal_cents\":" + (2 * 2_500 + 1_800 + 1_200)));
        String id = first.substring(first.indexOf("cart_"), first.indexOf("cart_") + 17);
        assertTrue(get("/api/cart").body().contains(id));
    }

    @Test
    void setAndRemoveItems() throws Exception {
        assertTrue(post("/api/cart/items", "sku=SKU-MOUSE&quantity=2", null).body().contains("SKU-MOUSE"));
        assertFalse(post("/api/cart/items", "sku=SKU-MUG&quantity=0", null).body().contains("SKU-MUG"));
        assertEquals(400, post("/api/cart/items", "sku=SKU-NOPE&quantity=1", null).statusCode());
        assertEquals(400, post("/api/cart/items", "sku=SKU-TEE&quantity=x", null).statusCode());
    }

    @Test
    void checkoutConfirmsAndClearsCart() throws Exception {
        String order = post("/api/checkout", FORM + "tok_test_web", "k1").body();
        assertTrue(order.contains("\"status\":\"confirmed\""), order);
        assertTrue(order.contains("8_recommendations"));
        assertTrue(get("/api/cart").body().contains("\"lines\":[]"));
        String id = order.substring(order.indexOf("ord_"), order.indexOf("ord_") + 16);
        assertTrue(get("/api/orders/" + id).body().contains("\"status\":\"confirmed\""));
    }

    @Test
    void replayedKeyReturnsSameOrderWithoutSecondCharge() throws Exception {
        String first = post("/api/checkout", FORM + "tok_test_web", "same").body();
        String again = post("/api/checkout", FORM + "tok_test_web", "same").body();
        assertEquals(first, again);
        assertEquals(1, shop.orchestrator().services.payments.charges.size());
    }

    @Test
    void declinedCardKeepsTheCart() throws Exception {
        String order = post("/api/checkout", FORM + "tok_fail_web", "k2").body();
        assertTrue(order.contains("\"status\":\"failed\"") && order.contains("\"charge_id\":null"), order);
        assertFalse(get("/api/cart").body().contains("\"lines\":[]"));
    }

    @Test
    void emptyCartAndMissingFieldsAreRejected() throws Exception {
        assertEquals(400, post("/api/checkout", "email=a%40example.com", null).statusCode());
        for (String sku : new String[] {"SKU-TEE", "SKU-MUG", "SKU-CABLE"}) {
            post("/api/cart/items", "sku=" + sku + "&quantity=0", null);
        }
        assertTrue(post("/api/checkout", FORM + "tok_test_web", null).body().contains("cart is empty"));
    }
}
