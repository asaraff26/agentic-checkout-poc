package io.github.asaraff26.checkout.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.asaraff26.checkout.CheckoutOrchestrator;
import io.github.asaraff26.checkout.Settings;
import io.github.asaraff26.checkout.domain.Address;
import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.Customer;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.OrderStatus;
import io.github.asaraff26.checkout.domain.PaymentMethod;
import io.github.asaraff26.checkout.domain.StepRecord;
import io.github.asaraff26.checkout.services.Catalog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Local shop: a cart page that feeds front door H, on the JDK's built-in HTTP server (no dependencies).
 * Same page ({@code web/shop.html}) and same JSON API as the Python implementation. See design/LOCAL_SHOP.md.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.mainClass=io.github.asaraff26.checkout.web.ShopServer
 *   open http://127.0.0.1:8080/   (port: SHOP_PORT, default 8080)
 *   # from a Windows browser when this runs in WSL (NAT networking): SHOP_BIND=0.0.0.0, then http://localhost:8080/
 *
 *   # carts and orders in DynamoDB on the AWS Emulator instead of memory:
 *   source ../scripts/aws-emulator-env.sh     # sets STORE_BACKEND=dynamodb
 *   mvn -Paws -q compile exec:java -Dexec.mainClass=io.github.asaraff26.checkout.web.ShopServer
 * </pre>
 */
public final class ShopServer {
    private static final String COOKIE = "cart_id";
    private static final List<String> REQUIRED = List.of("email", "line1", "city", "region", "postal_code", "card");

    private final CheckoutOrchestrator orchestrator;
    private final ShopStores stores;
    private final CartStore carts;
    private final OrderStore orders;
    private final byte[] page;
    private HttpServer server;

    public ShopServer(CheckoutOrchestrator orchestrator) {
        this(orchestrator, ShopStores.memory());
    }

    public ShopServer(CheckoutOrchestrator orchestrator, ShopStores stores) {
        this.orchestrator = orchestrator;
        this.stores = stores;
        this.carts = stores.carts();
        this.orders = stores.orders();
        try (InputStream in = ShopServer.class.getResourceAsStream("/web/shop.html")) {
            if (in == null) {
                throw new IllegalStateException("web/shop.html is not on the classpath; build with Maven");
            }
            this.page = in.readAllBytes();
        } catch (IOException err) {
            throw new IllegalStateException(err);
        }
    }

    /** Starts listening on 127.0.0.1. Port 0 picks a free port. */
    public int start(int port) throws IOException {
        return start("127.0.0.1", port);
    }

    /** @param bind "127.0.0.1" (this machine only) or "0.0.0.0" (all interfaces, e.g. so Windows can reach WSL) */
    public int start(String bind, int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        server.createContext("/", this::handle);
        server.start();
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    public CheckoutOrchestrator orchestrator() {
        return orchestrator;
    }

    public static void main(String[] args) throws IOException {
        String envPort = System.getenv("SHOP_PORT");
        int port = envPort == null || envPort.isBlank() ? 8080 : Integer.parseInt(envPort);
        Settings settings = Settings.fromEnv();
        ShopStores stores = ShopStores.forBackend(env("STORE_BACKEND", "memory").toLowerCase(),
                env("DYNAMO_TABLE", "agentic-checkout"));
        String bind = env("SHOP_BIND", "127.0.0.1");
        int bound = new ShopServer(new CheckoutOrchestrator(settings), stores).start(bind, port);
        System.out.printf("Local shop (Java, version %s, decisions: %s, store: %s) on http://%s:%d/%n",
                settings.version(), settings.decisionBackend(), stores.backend(),
                bind.equals("0.0.0.0") ? "localhost" : bind, bound);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    // ---- routing ----

    private void handle(HttpExchange ex) throws IOException {
        try {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            if (method.equals("GET") && path.equals("/")) {
                send(ex, 200, "text/html; charset=utf-8", page);
            } else if (method.equals("GET") && path.equals("/health")) {
                json(ex, 200, health());
            } else if (method.equals("GET") && path.equals("/api/catalog")) {
                json(ex, 200, catalog());
            } else if (method.equals("GET") && path.equals("/api/cart")) {
                json(ex, 200, cartFor(ex).view());
            } else if (method.equals("POST") && path.equals("/api/cart/items")) {
                json(ex, 200, setItem(ex));
            } else if (method.equals("POST") && path.equals("/api/checkout")) {
                rawJson(ex, 200, checkout(ex));
            } else if (method.equals("GET") && path.startsWith("/api/orders/")) {
                String view = orders.get(path.substring("/api/orders/".length()));
                if (view == null) {
                    json(ex, 404, Map.of("detail", "order not found"));
                } else {
                    rawJson(ex, 200, view);
                }
            } else {
                json(ex, 404, Map.of("detail", "not found"));
            }
        } catch (IllegalArgumentException err) {
            json(ex, 400, Map.of("detail", err.getMessage()));
        } catch (RuntimeException err) {
            json(ex, 500, Map.of("detail", err.toString()));
        } finally {
            ex.close();
        }
    }

    // ---- handlers ----

    private Map<String, Object> health() {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("status", "ok");
        h.put("implementation", "java");
        h.put("version", orchestrator.settings.version().name());
        h.put("decision_backend", orchestrator.settings.decisionBackend());
        h.put("store_backend", stores.backend());
        return h;
    }

    private static List<Object> catalog() {
        List<Object> items = new ArrayList<>();
        for (CartLine line : Catalog.ITEMS.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sku", line.sku());
            item.put("name", line.name());
            item.put("unit_price_cents", line.unitPriceCents());
            item.put("tags", line.tags());
            items.add(item);
        }
        return items;
    }

    private Map<String, Object> setItem(HttpExchange ex) throws IOException {
        Map<String, String> form = form(ex);
        CartStore.Cart cart = cartFor(ex);
        int quantity;
        try {
            quantity = Integer.parseInt(form.getOrDefault("quantity", ""));
        } catch (NumberFormatException err) {
            throw new IllegalArgumentException("quantity must be a whole number");
        }
        carts.setQuantity(cart, form.get("sku"), quantity);
        return cart.view();
    }

    /** @return the order view as JSON */
    private String checkout(HttpExchange ex) throws IOException {
        Map<String, String> form = form(ex);
        List<String> missing = REQUIRED.stream().filter(f -> form.getOrDefault(f, "").isEmpty()).toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("missing: " + String.join(", ", missing));
        }
        CartStore.Cart cart = cartFor(ex);
        String header = ex.getRequestHeaders().getFirst("Idempotency-Key");
        String key = header == null || header.isBlank() ? "web-" + UUID.randomUUID() : header;
        String replay = orders.findByKey(key);
        if (replay != null) {
            return replay; // same order, even though a confirmed order emptied the cart
        }
        List<CartLine> lines = cart.lines();
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("cart is empty");
        }

        Address address = new Address(form.get("line1"), form.get("city"), form.get("region"),
                form.get("postal_code"), "US");
        Map<String, Object> signals = new HashMap<>();
        signals.put("ip_country", form.getOrDefault("ip_country", "").isEmpty() ? "US" : form.get("ip_country"));
        signals.put("attempts_last_hour", 0);
        CheckoutRequest request = new CheckoutRequest(lines,
                // Fixed demo shopper: an established account, so a normal order passes the fraud check.
                new Customer("cus_web_demo", form.get("email"), "Demo Shopper", "demo", 3, 400),
                new PaymentMethod(form.get("card"), "4242"), address, address, Channel.HUMAN, signals, null, key);

        Order order;
        synchronized (orchestrator) { // the orchestrator and in-memory services are not thread-safe
            order = orchestrator.run(request);
        }
        String view = Json.write(orderView(order));
        orders.save(order.id, key, view);
        if (order.status == OrderStatus.CONFIRMED) {
            carts.clear(cart);
        }
        return view;
    }

    static Map<String, Object> orderView(Order order) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("order_id", order.id);
        v.put("status", order.status.name().toLowerCase());
        v.put("message", order.failure);
        v.put("subtotal_cents", order.subtotalCents);
        v.put("tax_cents", order.taxCents);
        v.put("total_cents", order.totalCents);
        v.put("fraud_verdict", order.fraudVerdict == null ? null : order.fraudVerdict.name().toLowerCase());
        v.put("charge_id", order.chargeId);
        v.put("warehouse", order.warehouse);
        v.put("email_variant", order.emailVariant);
        v.put("recommendations", order.recommendations);
        List<Object> trace = new ArrayList<>();
        for (StepRecord r : order.trace) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("step", r.step());
            row.put("outcome", r.outcome());
            row.put("note", r.note());
            row.put("ai_used", r.aiUsed());
            row.put("ai_fallback", r.aiFallback());
            row.put("tokens_in", r.tokensIn());
            row.put("tokens_out", r.tokensOut());
            trace.add(row);
        }
        v.put("trace", trace);
        return v;
    }

    // ---- HTTP helpers ----

    private CartStore.Cart cartFor(HttpExchange ex) {
        String cartId = null;
        String cookies = ex.getRequestHeaders().getFirst("Cookie");
        if (cookies != null) {
            for (String part : cookies.split(";")) {
                String[] kv = part.trim().split("=", 2);
                if (kv.length == 2 && kv[0].equals(COOKIE)) {
                    cartId = kv[1];
                }
            }
        }
        CartStore.Cart cart = carts.getOrCreate(cartId);
        ex.getResponseHeaders().set("Set-Cookie", COOKIE + "=" + cart.id + "; Path=/; HttpOnly; SameSite=Lax");
        return cart;
    }

    private static Map<String, String> form(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> form = new HashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            String[] kv = pair.split("=", 2);
            String name = URLDecoder.decode(kv[0], StandardCharsets.UTF_8);
            String value = kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8).strip() : "";
            form.putIfAbsent(name, value);
        }
        return form;
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        rawJson(ex, status, Json.write(body));
    }

    private static void rawJson(HttpExchange ex, int status, String body) throws IOException {
        send(ex, status, "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(body);
        }
    }
}
