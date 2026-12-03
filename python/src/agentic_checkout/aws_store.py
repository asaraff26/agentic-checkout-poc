"""DynamoDB cart and order stores (STORE_BACKEND=dynamodb). See design/LOCAL_SHOP.md.

Meant for the AWS Emulator: the endpoint, credentials and CA bundle come from the
standard AWS environment variables (scripts/aws-emulator-env.sh sets them). To stop
a missing AWS_ENDPOINT_URL from silently creating a table in a real account, real
AWS needs ALLOW_REAL_AWS=1.

One table, string partition key "pk":
  cart#<cart id>   quantities (map sku -> number), version
  order#<order id> view (the order view as JSON)
  idem#<key>       order_id
Install with: pip install -e ".[aws]"
"""
from __future__ import annotations

import json
import os

from .cart import STARTER_CART, Cart, check_quantity, new_cart_id


def _client():
    import boto3  # optional dependency, imported only for this backend

    if not os.getenv("AWS_ENDPOINT_URL") and os.getenv("ALLOW_REAL_AWS") != "1":
        raise RuntimeError(
            "STORE_BACKEND=dynamodb but AWS_ENDPOINT_URL is not set. Run `source scripts/aws-emulator-env.sh` "
            "for the AWS Emulator, or set ALLOW_REAL_AWS=1 to use a real AWS account."
        )
    return boto3.client("dynamodb")


def ensure_table(client, table: str) -> None:
    try:
        client.describe_table(TableName=table)
        return
    except client.exceptions.ResourceNotFoundException:
        pass
    client.create_table(
        TableName=table,
        BillingMode="PAY_PER_REQUEST",
        AttributeDefinitions=[{"AttributeName": "pk", "AttributeType": "S"}],
        KeySchema=[{"AttributeName": "pk", "KeyType": "HASH"}],
    )
    # A new table takes a few seconds to become ACTIVE and rejects writes until then.
    client.get_waiter("table_exists").wait(TableName=table, WaiterConfig={"Delay": 1, "MaxAttempts": 60})


def _cart_from_item(item: dict) -> Cart:
    return Cart(
        id=item["pk"]["S"].removeprefix("cart#"),
        quantities={sku: int(v["N"]) for sku, v in item.get("quantities", {}).get("M", {}).items()},
        version=int(item["version"]["N"]),
    )


class DynamoCartStore:
    def __init__(self, client, table: str) -> None:
        self.client, self.table = client, table

    def get_or_create(self, cart_id: str | None) -> Cart:
        if cart_id:
            found = self.client.get_item(TableName=self.table, Key={"pk": {"S": f"cart#{cart_id}"}},
                                         ConsistentRead=True).get("Item")
            if found:
                return _cart_from_item(found)
        cart = Cart(id=new_cart_id(), quantities=dict(STARTER_CART))
        self.client.put_item(TableName=self.table, Item={
            "pk": {"S": f"cart#{cart.id}"},
            "quantities": {"M": {sku: {"N": str(q)} for sku, q in cart.quantities.items()}},
            "version": {"N": "0"},
        })
        return cart

    def set_quantity(self, cart: Cart, sku: str, quantity: int) -> Cart:
        check_quantity(sku, quantity)
        update = "REMOVE quantities.#sku ADD version :one" if quantity == 0 else \
            "SET quantities.#sku = :q ADD version :one"
        values = {":one": {"N": "1"}} | ({} if quantity == 0 else {":q": {"N": str(quantity)}})
        return self._update(cart, update, {"#sku": sku}, values)

    def clear(self, cart: Cart) -> Cart:
        return self._update(cart, "SET quantities = :empty ADD version :one", None,
                            {":empty": {"M": {}}, ":one": {"N": "1"}})

    def _update(self, cart: Cart, expression: str, names: dict | None, values: dict) -> Cart:
        args = dict(TableName=self.table, Key={"pk": {"S": f"cart#{cart.id}"}}, UpdateExpression=expression,
                    ExpressionAttributeValues=values, ReturnValues="ALL_NEW")
        if names:
            args["ExpressionAttributeNames"] = names
        fresh = _cart_from_item(self.client.update_item(**args)["Attributes"])
        cart.quantities, cart.version = fresh.quantities, fresh.version
        return cart


class DynamoOrderStore:
    def __init__(self, client, table: str) -> None:
        self.client, self.table = client, table

    def save(self, view: dict, idempotency_key: str) -> None:
        self.client.put_item(TableName=self.table, Item={
            "pk": {"S": f"order#{view['order_id']}"}, "view": {"S": json.dumps(view)}})
        self.client.put_item(TableName=self.table, Item={
            "pk": {"S": f"idem#{idempotency_key}"}, "order_id": {"S": view["order_id"]}})

    def get(self, order_id: str) -> dict | None:
        item = self._get(f"order#{order_id}")
        return json.loads(item["view"]["S"]) if item else None

    def find_by_key(self, idempotency_key: str) -> dict | None:
        item = self._get(f"idem#{idempotency_key}")
        return self.get(item["order_id"]["S"]) if item else None

    def _get(self, pk: str) -> dict | None:
        return self.client.get_item(TableName=self.table, Key={"pk": {"S": pk}}, ConsistentRead=True).get("Item")


def dynamo_stores(table: str) -> tuple[DynamoCartStore, DynamoOrderStore]:
    client = _client()
    ensure_table(client, table)
    return DynamoCartStore(client, table), DynamoOrderStore(client, table)
