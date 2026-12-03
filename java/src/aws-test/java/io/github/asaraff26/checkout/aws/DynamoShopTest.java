package io.github.asaraff26.checkout.aws;

import io.github.asaraff26.checkout.CheckoutOrchestrator;
import io.github.asaraff26.checkout.Settings;
import io.github.asaraff26.checkout.web.ShopServer;
import io.github.asaraff26.checkout.web.ShopStores;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The local shop on DynamoDB in the AWS Emulator, same case as python/tests/test_aws_emulator.py.
 * Skipped unless this shell points at a running emulator:
 * <pre>
 *   aws-emulator --telemetry off &amp;
 *   source ../scripts/aws-emulator-env.sh
 *   mvn -Paws test
 * </pre>
 */
class DynamoShopTest {
    private static final String FORM = "email=a%40example.com&line1=1+Main+St&city=Naperville&region=IL"
            + "&postal_code=60540&ip_country=US&card=tok_test_web";
    private static String table;

    @BeforeAll
    static void needsEmulator() {
        String endpoint = System.getenv("AWS_ENDPOINT_URL");
        assumeTrue(endpoint != null && endpoint.contains("127.0.0.1"), "AWS Emulator not configured");
        table = "test-shop-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void restOfTheJvmStillDoesNotTrustTheEmulator() {
        // Only the DynamoDB client trusts the emulator's CA; a plain JDK client must still reject it.
        HttpRequest health = HttpRequest.newBuilder(URI.create(System.getenv("AWS_ENDPOINT_URL") + "/__admin/health")).build();
        assertThrows(SSLHandshakeException.class, () -> HttpClient.newHttpClient().send(health, HttpResponse.BodyHandlers.ofString()));
    }

    @Test
    void cartAndOrderLiveInDynamoDb() throws Exception {
        ShopServer shop = new ShopServer(new CheckoutOrchestrator(Settings.defaults()), ShopStores.forBackend("dynamodb", table));
        String base = "http://127.0.0.1:" + shop.start(0);
        CookieManager cookies = new CookieManager();
        HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        try {
            assertTrue(get(http, base + "/health").contains("\"store_backend\":\"dynamodb\""));
            String cart = post(http, base + "/api/cart/items", "sku=SKU-MOUSE&quantity=2", null);
            assertTrue(cart.contains("\"version\":1") && cart.contains("SKU-MOUSE"), cart);
            String order = post(http, base + "/api/checkout", FORM, "dyn-1");
            assertTrue(order.contains("\"status\":\"confirmed\""), order);
            assertTrue(get(http, base + "/api/cart").contains("\"lines\":[]"));
        } finally {
            shop.stop();
        }

        // A second server on the same table (a restart, as far as the shop knows) still has the cart and order,
        // and a replayed key returns the order without running the checkout again.
        ShopServer fresh = new ShopServer(new CheckoutOrchestrator(Settings.defaults()), ShopStores.forBackend("dynamodb", table));
        String base2 = "http://127.0.0.1:" + fresh.start(0);
        CookieManager cookies2 = new CookieManager();
        for (HttpCookie c : cookies.getCookieStore().getCookies()) {
            cookies2.getCookieStore().add(URI.create(base2), c);
        }
        HttpClient http2 = HttpClient.newBuilder().cookieHandler(cookies2).build();
        try {
            String replay = post(http2, base2 + "/api/checkout", FORM, "dyn-1");
            assertTrue(replay.contains("\"status\":\"confirmed\""), replay);
            String id = replay.substring(replay.indexOf("ord_"), replay.indexOf("ord_") + 16);
            assertEquals(replay, get(http2, base2 + "/api/orders/" + id));
            assertEquals(0, fresh.orchestrator().services.payments.charges.size()); // nothing re-run
        } finally {
            fresh.stop();
        }
    }

    private static String get(HttpClient http, String url) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString()).body();
    }

    private static String post(HttpClient http, String url, String form, String key) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form));
        if (key != null) {
            req.header("Idempotency-Key", key);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString()).body();
    }
}
