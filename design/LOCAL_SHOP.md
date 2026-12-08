# Local shop: cart page into the checkout flow

A local website for trying the checkout by hand. A shopper sees a cart with a few items already in it, changes it, fills in an address and a test card, and places the order. The cart goes through front door H into the same eight-step checkout the simulations use, and the page shows the order and what each step did.

Both implementations serve the **same page** (`web/shop.html`) and the **same JSON API** below, so they can be compared side by side.

| Implementation | Start | URL |
|---|---|---|
| Python (FastAPI), `STORE_BACKEND=memory` or `dynamodb` | `uvicorn agentic_checkout.app:app` | http://127.0.0.1:8000/ |
| Java (JDK `HttpServer`; `STORE_BACKEND=dynamodb` needs `mvn -Paws`) | `mvn -q compile exec:java -Dexec.mainClass=io.github.asaraff26.checkout.web.ShopServer` | http://127.0.0.1:8080/ |

Both listen on `127.0.0.1` only by default. **Windows browser, app in WSL (NAT networking, the default):** Windows cannot reach a WSL server bound to `127.0.0.1`, so bind to all interfaces: `SHOP_BIND=0.0.0.0` for Java, `--host 0.0.0.0` for uvicorn. Then http://localhost:8080/ or :8000/ works from Windows.

## Storage

The shop talks to two store interfaces, and the `STORE_BACKEND` setting picks what is behind them:

| `STORE_BACKEND` | Where carts and orders live | Lost when |
|---|---|---|
| `memory` (default) | maps in the app process | the app restarts |
| `dynamodb` | one DynamoDB table (`DYNAMO_TABLE`, default `agentic-checkout`), meant for the [AWS Emulator](https://docs.aws.amazon.com/emulator/latest/userguide/getting-started.html) | the emulator stops (it keeps everything in memory) |

- **Cart store:** get or create by cart ID, set a quantity, clear. A cart is SKU → quantity plus a version bumped on every change. The cart ID is kept in a `cart_id` cookie. A new cart starts with a T-shirt, a mug and a USB-C cable. Lines are always shown in catalog order.
- **Order store:** save the order view under its order ID and its idempotency key; get by order ID; find by idempotency key. This is the Order store of [ORDER_MODEL.md](ORDER_MODEL.md) in its first form; it keeps the view the shop returns, not the full Order.
- **DynamoDB table:** on-demand, string partition key `pk`, created at startup if missing (a new table takes a few seconds to become active). Items: `cart#<id>` (`quantities` map, `version`), `order#<id>` (`view`, the order view as JSON), `idem#<key>` (`order_id`).
- **Safety:** with `STORE_BACKEND=dynamodb` the app refuses to start unless `AWS_ENDPOINT_URL` is set (the emulator) or `ALLOW_REAL_AWS=1` is set on purpose, so a missing variable cannot create a table in a real account.

### Running on the AWS Emulator

```bash
aws-emulator --telemetry off                 # terminal 1; port 9297; telemetry is on unless turned off
source scripts/aws-emulator-env.sh           # terminal 2; points the AWS SDKs at it, sets STORE_BACKEND=dynamodb
cd python && uvicorn agentic_checkout.app:app
# or: cd java && mvn -Paws -q compile exec:java -Dexec.mainClass=io.github.asaraff26.checkout.web.ShopServer
```

Both implementations use the same table layout, so an order placed through one can be read by the other.

**Java and the emulator's certificate.** The emulator serves HTTPS with a certificate it makes itself on every start. Python's SDK trusts it through `AWS_CA_BUNDLE`. The Java SDK ignores that variable, and the emulator guide's Java setting (`-Djavax.net.ssl.trustStore=...` in `JAVA_TOOL_OPTIONS`) replaces the trust store of every JVM in the shell, Maven included, so nothing else could make HTTPS calls. Instead, the Java DynamoDB client reads `AWS_CA_BUNDLE` itself and trusts that certificate on its own connection only; the rest of the JVM is unchanged. A test (`DynamoShopTest`) checks that a plain JDK client still rejects the emulator.

`scripts/aws-emulator-env.sh` sets the variables from the emulator's user guide: endpoint `https://127.0.0.1:9297`, the credentials and CA certificate the emulator writes to `~/.aws/emulator/9297/` on each start, region `us-east-1`, and it unsets real AWS credentials. The emulator does not evaluate IAM policies, so it says nothing about permissions.

## Flow

```mermaid
sequenceDiagram
    actor Shopper
    participant Page as shop.html
    participant Shop as Shop API
    participant Carts as Cart store (memory)
    participant Core as Checkout orchestrator

    Shopper->>Page: open /
    Page->>Shop: GET /api/cart
    Shop->>Carts: get or create (seeded)
    Shopper->>Page: change quantities, fill address and card
    Page->>Shop: POST /api/cart/items
    Shopper->>Page: Place order
    Page->>Shop: POST /api/checkout (Idempotency-Key)
    Shop->>Carts: read cart lines
    Shop->>Core: CheckoutRequest, channel human
    Core-->>Shop: Order (status, totals, trace)
    Shop->>Carts: clear cart if Confirmed
    Shop-->>Page: order view
    Page-->>Shopper: status, totals, the eight steps
```

## API

Request bodies are form-encoded (`application/x-www-form-urlencoded`), so neither side needs a JSON parser. Responses are JSON. Money is integer cents.

| Method and path | Body | Returns |
|---|---|---|
| `GET /` | | the page |
| `GET /health` | | `implementation`, `version`, `decision_backend` |
| `GET /api/catalog` | | list of `{sku, name, unit_price_cents, tags}` |
| `GET /api/cart` | | cart view |
| `POST /api/cart/items` | `sku`, `quantity` (sets the quantity; 0 removes the line) | cart view |
| `POST /api/checkout` | `email`, `line1`, `city`, `region`, `postal_code`, `card` (`tok_test_...` or `tok_fail_...`), `ip_country` (default `US`); header `Idempotency-Key` | order view |
| `GET /api/orders/{id}` | | order view, or 404 |

**Cart view:** `{cart_id, version, lines: [{sku, name, unit_price_cents, quantity, line_total_cents}], subtotal_cents}`

**Order view:** `{order_id, status, message, subtotal_cents, tax_cents, total_cents, fraud_verdict, charge_id, warehouse, email_variant, recommendations, trace: [{step, outcome, note, ai_used, ai_fallback, tokens_in, tokens_out}]}`

Errors: unknown SKU, a quantity below 0, an empty cart or a missing field return 400 with `{detail}`.

## Rules

- **The page makes one idempotency key per attempt to place the order.** A double click or a replayed request returns the same order and never charges twice. The key is looked up before the cart is read, because a confirmed order has already emptied the cart. After a failed attempt (for example a declined card) the next attempt uses a new key.
- The cart is cleared only when the order is Confirmed. If it fails, the cart stays so the shopper can fix it and try again.
- The shopper is a fixed demo customer (400-day-old account, 3 earlier orders), so a normal order passes the fraud check. Billing and shipping use the same address.
- To try the failure paths from the page, pick the declined card (`tok_fail_web`, which fails at step 4 with no money moved) or a non-US IP country (the fraud check sends the order to the external risk check or declines it, per D-011; the current code still shows the older "held for review" result until it is regenerated from the design).
- Test data only: tokens are fake, no card numbers, no real customers.
