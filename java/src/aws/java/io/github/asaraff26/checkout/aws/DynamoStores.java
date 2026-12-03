package io.github.asaraff26.checkout.aws;

import io.github.asaraff26.checkout.web.CartStore;
import io.github.asaraff26.checkout.web.OrderStore;
import io.github.asaraff26.checkout.web.ShopStores;
import software.amazon.awssdk.core.client.config.SdkAdvancedClientOption;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * DynamoDB cart and order stores (STORE_BACKEND=dynamodb). Same table layout as the Python version
 * (design/LOCAL_SHOP.md): one table, string partition key "pk", items cart#, order#, idem#.
 *
 * <p>Meant for the AWS Emulator. The endpoint, region and credentials come from the standard AWS environment
 * variables that scripts/aws-emulator-env.sh sets. A real account needs ALLOW_REAL_AWS=1.
 *
 * <p>TLS: the emulator's certificate is self-made, and the Java SDK does not read AWS_CA_BUNDLE. Rather than
 * replacing the trust store of the whole JVM (which would break every other HTTPS call, Maven's included),
 * this client alone is given a trust manager built from the AWS_CA_BUNDLE file.
 */
public final class DynamoStores {
    private DynamoStores() {
    }

    /** Called by name from {@link ShopStores#forBackend}. */
    public static ShopStores create(String table) {
        DynamoDbClient client = client();
        ensureTable(client, table);
        return new ShopStores("dynamodb", new Carts(client, table), new Orders(client, table));
    }

    static DynamoDbClient client() {
        String endpoint = System.getenv("AWS_ENDPOINT_URL");
        if ((endpoint == null || endpoint.isBlank()) && !"1".equals(System.getenv("ALLOW_REAL_AWS"))) {
            throw new IllegalStateException("STORE_BACKEND=dynamodb but AWS_ENDPOINT_URL is not set. Run "
                    + "`source scripts/aws-emulator-env.sh` for the AWS Emulator, or set ALLOW_REAL_AWS=1 for a real account.");
        }
        UrlConnectionHttpClient.Builder http = UrlConnectionHttpClient.builder();
        String caBundle = System.getenv("AWS_CA_BUNDLE");
        if (caBundle != null && !caBundle.isBlank()) {
            TrustManager[] trust = trustManagers(Path.of(caBundle));
            http.tlsTrustManagersProvider(() -> trust); // this client only; the JVM default is untouched
        }
        DynamoDbClientBuilder builder = DynamoDbClient.builder()
                .httpClient(http.build())
                .overrideConfiguration(o -> o.putAdvancedOption(SdkAdvancedClientOption.DISABLE_HOST_PREFIX_INJECTION, true));
        if (endpoint != null && !endpoint.isBlank()) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build(); // region and credentials: the SDK's default chains (AWS_REGION, credentials file)
    }

    /** Trust exactly the certificates in a PEM file (the emulator's CA). */
    static TrustManager[] trustManagers(Path pem) {
        try (InputStream in = Files.newInputStream(pem)) {
            KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
            store.load(null, null);
            int i = 0;
            for (Certificate cert : CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                store.setCertificateEntry("ca-" + i++, cert);
            }
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(store);
            return factory.getTrustManagers();
        } catch (IOException | GeneralSecurityException err) {
            throw new IllegalStateException("cannot read the CA bundle " + pem + ": " + err.getMessage(), err);
        }
    }

    static void ensureTable(DynamoDbClient client, String table) {
        try {
            client.describeTable(r -> r.tableName(table));
            return;
        } catch (ResourceNotFoundException missing) {
            // create it below
        }
        client.createTable(r -> r.tableName(table)
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .attributeDefinitions(AttributeDefinition.builder().attributeName("pk").attributeType(ScalarAttributeType.S).build())
                .keySchema(KeySchemaElement.builder().attributeName("pk").keyType(KeyType.HASH).build()));
        // A new table takes a few seconds to become ACTIVE and rejects writes until then.
        client.waiter().waitUntilTableExists(r -> r.tableName(table));
    }

    private static Map<String, AttributeValue> key(String pk) {
        return Map.of("pk", AttributeValue.fromS(pk));
    }

    static final class Carts implements CartStore {
        private final DynamoDbClient client;
        private final String table;

        Carts(DynamoDbClient client, String table) {
            this.client = client;
            this.table = table;
        }

        @Override
        public Cart getOrCreate(String cartId) {
            if (cartId != null) {
                Map<String, AttributeValue> item = client.getItem(r -> r.tableName(table)
                        .key(key("cart#" + cartId)).consistentRead(true)).item();
                if (item != null && !item.isEmpty()) {
                    return new Cart(cartId, quantities(item), Integer.parseInt(item.get("version").n()));
                }
            }
            Cart cart = new Cart(CartStore.newCartId(), STARTER_CART, 0);
            Map<String, AttributeValue> qty = new HashMap<>();
            cart.quantities.forEach((sku, q) -> qty.put(sku, AttributeValue.fromN(q.toString())));
            Map<String, AttributeValue> item = new HashMap<>(key("cart#" + cart.id));
            item.put("quantities", AttributeValue.fromM(qty));
            item.put("version", AttributeValue.fromN("0"));
            client.putItem(r -> r.tableName(table).item(item));
            return cart;
        }

        @Override
        public Cart setQuantity(Cart cart, String sku, int quantity) {
            CartStore.checkQuantity(sku, quantity);
            Map<String, AttributeValue> values = new HashMap<>();
            values.put(":one", AttributeValue.fromN("1"));
            String expression;
            if (quantity == 0) {
                expression = "REMOVE quantities.#sku ADD version :one";
            } else {
                expression = "SET quantities.#sku = :q ADD version :one";
                values.put(":q", AttributeValue.fromN(Integer.toString(quantity)));
            }
            return update(cart, UpdateItemRequest.builder().updateExpression(expression)
                    .expressionAttributeNames(Map.of("#sku", sku)).expressionAttributeValues(values));
        }

        @Override
        public Cart clear(Cart cart) {
            return update(cart, UpdateItemRequest.builder().updateExpression("SET quantities = :empty ADD version :one")
                    .expressionAttributeValues(Map.of(":empty", AttributeValue.fromM(Map.of()), ":one", AttributeValue.fromN("1"))));
        }

        private Cart update(Cart cart, UpdateItemRequest.Builder request) {
            Map<String, AttributeValue> saved = client.updateItem(request.tableName(table)
                    .key(key("cart#" + cart.id)).returnValues(ReturnValue.ALL_NEW).build()).attributes();
            cart.replaceWith(quantities(saved), Integer.parseInt(saved.get("version").n()));
            return cart;
        }

        private static Map<String, Integer> quantities(Map<String, AttributeValue> item) {
            Map<String, Integer> out = new LinkedHashMap<>();
            AttributeValue map = item.get("quantities");
            if (map != null && map.hasM()) {
                map.m().forEach((sku, v) -> out.put(sku, Integer.parseInt(v.n())));
            }
            return out;
        }
    }

    static final class Orders implements OrderStore {
        private final DynamoDbClient client;
        private final String table;

        Orders(DynamoDbClient client, String table) {
            this.client = client;
            this.table = table;
        }

        @Override
        public void save(String orderId, String idempotencyKey, String viewJson) {
            Map<String, AttributeValue> order = new HashMap<>(key("order#" + orderId));
            order.put("view", AttributeValue.fromS(viewJson));
            client.putItem(r -> r.tableName(table).item(order));
            Map<String, AttributeValue> idem = new HashMap<>(key("idem#" + idempotencyKey));
            idem.put("order_id", AttributeValue.fromS(orderId));
            client.putItem(r -> r.tableName(table).item(idem));
        }

        @Override
        public String get(String orderId) {
            Map<String, AttributeValue> item = find("order#" + orderId);
            return item == null ? null : item.get("view").s();
        }

        @Override
        public String findByKey(String idempotencyKey) {
            Map<String, AttributeValue> item = find("idem#" + idempotencyKey);
            return item == null ? null : get(item.get("order_id").s());
        }

        private Map<String, AttributeValue> find(String pk) {
            Map<String, AttributeValue> item = client.getItem(r -> r.tableName(table).key(key(pk)).consistentRead(true)).item();
            return item == null || item.isEmpty() ? null : item;
        }
    }
}
