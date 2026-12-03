package io.github.asaraff26.checkout.web;

/**
 * The cart and order stores behind the local shop, picked by STORE_BACKEND (memory or dynamodb).
 *
 * <p>The DynamoDB stores need the AWS SDK, which only the {@code aws} Maven profile adds, so they are loaded
 * by name: the default build compiles and runs without them.
 */
public record ShopStores(String backend, CartStore carts, OrderStore orders) {
    static final String DYNAMO_FACTORY = "io.github.asaraff26.checkout.aws.DynamoStores";

    public static ShopStores memory() {
        return new ShopStores("memory", new MemoryCartStore(), new OrderStore.Memory());
    }

    public static ShopStores forBackend(String backend, String dynamoTable) {
        return switch (backend) {
            case "memory" -> memory();
            case "dynamodb" -> dynamo(dynamoTable);
            default -> throw new IllegalArgumentException("STORE_BACKEND must be memory or dynamodb, not " + backend);
        };
    }

    private static ShopStores dynamo(String table) {
        Class<?> factory;
        try {
            factory = Class.forName(DYNAMO_FACTORY);
        } catch (ClassNotFoundException err) {
            throw new IllegalStateException("STORE_BACKEND=dynamodb needs the AWS SDK: build and run with mvn -Paws");
        }
        try {
            return (ShopStores) factory.getMethod("create", String.class).invoke(null, table);
        } catch (java.lang.reflect.InvocationTargetException err) {
            throw err.getCause() instanceof RuntimeException re ? re : new IllegalStateException(err.getCause());
        } catch (ReflectiveOperationException err) {
            throw new IllegalStateException(err);
        }
    }
}
