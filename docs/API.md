# API reference

Base path: `/api/v1`. Content type: `application/json` (a PATCH accepts
`application/merge-patch+json` as well). Errors are RFC 9457 problem documents.

The machine readable version of this document is [`openapi.json`](openapi.json); it is exported from
a running instance (`GET /api-docs`).

## Conventions

### Headers

| Header | Direction | Meaning |
| --- | --- | --- |
| `Idempotency-Key` | request | Makes a `POST` replayable. The key is stored for 24 hours; a repeat returns the first result instead of creating a second order or exchange. |
| `If-Match` | request | The version the caller believes the resource has. Sent back from the `ETag` of the last read. |
| `X-Caller-Service` | request | The calling service. It is stored in the audit field `createdBy`. It is not validated in v1. |
| `X-Request-Id` | request / response | Correlation id. Generated when absent, echoed in the response and put in the MDC. |
| `Location` | response | The URI of the created order (on `201`). |
| `ETag` | response | `"<version>"` - the current version of the order. Send it back as `If-Match`. |

### Status codes

| Status | When |
| --- | --- |
| `200` | Read, replace, patch, search, list, exchange preview. |
| `201` | Order created, exchange created. |
| `400` | Malformed body, unknown property, bad parameter type. |
| `404` | Unknown order. |
| `409` | Conflict: status transition, immutable order, exchanged item, stale version, exchange limit. |
| `415` | Unsupported content type. |
| `422` | Business validation failed. The document carries `violations[]`. |
| `500` | Unexpected failure. No internal detail is exposed. |

### Problem document

```json
{
  "type": "https://order-platform.example.com/problems/validation-failed",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "The request body is not valid",
  "instance": "/api/v1/orders",
  "code": "VALIDATION_FAILED",
  "requestId": "0f1a...",
  "violations": [
    { "field": "currency", "code": "NOT_BLANK", "message": "currency is required" }
  ]
}
```

A business error adds its own properties, for example `outstandingAmount` and `priceDifference` on
`EXCHANGE_PAYMENT_INSUFFICIENT`, or `orderId` on `ORDER_NOT_FOUND`.

---

## POST /orders

Creates an order.

Request headers: `Idempotency-Key` (optional), `X-Caller-Service` (optional).

Request body:

| Field | Type | Required | Notes |
| --- | --- | --- | --- |
| `externalReference` | string | no | The cart or reference of the caller. Unique among the orders that carry one. |
| `currency` | string | yes | ISO-4217, three upper case letters. |
| `orderStartDate` | date | yes | `yyyy-MM-dd`. |
| `orderEndDate` | date | yes | `yyyy-MM-dd`. |
| `returnStartDate` | date | no | Derived as `orderEndDate + 1` day. A different value is rejected with `RETURN_START_DATE_MISMATCH`. |
| `returnEndDate` | date | no | Defaults to `orderEndDate + order.return.window-days`. |
| `returnCount` | integer | no | The number of allowed return/exchange actions. Defaults to `order.return.default-max-count`. |
| `status` | enum | no | Defaults to `CREATED`. |
| `customerDetails` | object | yes | See below. |
| `paymentDetails` | object | no | See below. |
| `items` | array | yes | At least one item. |

`customerDetails`: `customerId` (required), `firstName`, `lastName`, `email`, `phone`,
`billingAddress`, `shippingAddress`.
`paymentDetails`: `method` (required: `CARD`, `UPI`, `NET_BANKING`, `COD`, `WALLET`),
`status`, `amount`, `currency`, `transactionRef`, `paymentToken`, `cardBrand`, `cardLast4`, `paidAt`.
`items[]`: `itemId` (assigned by the server when absent), `productId`, `sku`, `name`, `category`,
`quantity`, `unitPrice`, `discount`, `tax`, `exchangeable`, `returnable`, `specifications`,
`vendorDetails`.

```bash
curl -i -X POST http://localhost:8080/api/v1/orders \
  -H 'Content-Type: application/json' \
  -H 'X-Caller-Service: checkout-service' \
  -H 'Idempotency-Key: demo-create-001' \
  -d '{"externalReference":"CART-88231","currency":"INR","orderStartDate":"2026-12-06",
       "orderEndDate":"2026-12-12","returnCount":1,
       "customerDetails":{"customerId":"CUST-1001","email":"asha@example.com"},
       "paymentDetails":{"method":"CARD","status":"CAPTURED","amount":4999.00,"currency":"INR",
                         "transactionRef":"TXN-77281"},
       "items":[{"productId":"P-100","sku":"TSHIRT-BLK-M","name":"Cotton T-Shirt",
                 "category":"APPAREL","quantity":1,"unitPrice":4499.00,"discount":0.00,"tax":500.00}]}'
```

`201 Created`, `Location: /api/v1/orders/ORD-...`:

```json
{
  "orderId": "ORD-1765012841234-4821",
  "status": "CREATED",
  "totalAmount": 4999.00,
  "currency": "INR",
  "returnStartDate": "2026-12-13",
  "returnEndDate": "2026-12-26",
  "createdAt": "2026-12-06T14:00:00Z"
}
```

Errors: `400 MALFORMED_REQUEST`, `422 VALIDATION_FAILED`, `422 RETURN_START_DATE_MISMATCH`,
`422 PAYMENT_AMOUNT_MISMATCH`.

## GET /orders/{orderId}

Reads an order. The response carries `ETag: "<version>"`.

```bash
curl -i http://localhost:8080/api/v1/orders/ORD-1765012841234-4821
```

`200 OK`:

```json
{
  "orderId": "ORD-1765012841234-4821",
  "version": 0,
  "status": "CREATED",
  "externalReference": "CART-88231",
  "currency": "INR",
  "orderStartDate": "2026-12-06",
  "orderEndDate": "2026-12-12",
  "returnStartDate": "2026-12-13",
  "returnEndDate": "2026-12-26",
  "returnCount": 1,
  "returnsUsed": 0,
  "customerDetails": { "customerId": "CUST-1001", "email": "asha@example.com" },
  "paymentDetails": { "method": "CARD", "status": "CAPTURED", "amount": 4999.00, "currency": "INR" },
  "items": [ { "itemId": "ITM-1", "productId": "P-100", "sku": "TSHIRT-BLK-M", "quantity": 1,
               "unitPrice": 4499.00, "exchangedQuantity": 0, "source": "ORDER" } ],
  "totalAmount": 4999.00,
  "financialSummary": { "orderTotal": 4999.00, "amountPaid": 4999.00, "refundDue": 0.00,
                        "amountOutstanding": 0.00 },
  "exchanges": [],
  "createdAt": "2026-12-06T14:00:00Z",
  "updatedAt": "2026-12-06T14:00:00Z",
  "createdBy": "checkout-service"
}
```

Errors: `404 ORDER_NOT_FOUND`.

## GET /orders

Searches orders. All parameters are optional and combine with AND.

| Parameter | Type | Notes |
| --- | --- | --- |
| `customerId` | string | Matches `customerDetails.customerId`. |
| `status` | enum | `CREATED`, `CONFIRMED`, `SHIPPED`, `DELIVERED`, `CANCELLED`, `CLOSED`. |
| `from`, `to` | instant | ISO-8601, inclusive bounds on `createdAt`. |
| `externalReference` | string | Exact match. |
| `page`, `size`, `sort` | | The usual Spring Data pageable parameters, `size` defaults to 20. |

```bash
curl "http://localhost:8080/api/v1/orders?customerId=CUST-1001&status=CREATED&page=0&size=20&sort=createdAt,desc"
```

`200 OK`:

```json
{
  "content": [ { "orderId": "ORD-...", "status": "CREATED", "totalAmount": 4999.00 } ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1,
  "first": true,
  "last": true
}
```

## PUT /orders/{orderId}

Replaces an order. The body has the same shape as the create body. `orderId`, `createdAt`,
`createdBy`, `version`, `exchanges`, `returnsUsed`, `deliveredAt` and the `exchangedQuantity` of the
items are preserved by the server and cannot be changed by the body.

Request header: `If-Match` (optional, recommended).

```bash
curl -i -X PUT http://localhost:8080/api/v1/orders/ORD-1765012841234-4821 \
  -H 'Content-Type: application/json' -H 'If-Match: "0"' \
  -d '{"externalReference":"CART-88231","currency":"INR","orderStartDate":"2026-12-06",
       "orderEndDate":"2026-12-12","returnCount":1,"status":"CONFIRMED",
       "customerDetails":{"customerId":"CUST-1001"},
       "items":[{"itemId":"ITM-1","productId":"P-100","sku":"TSHIRT-BLK-M","name":"Cotton T-Shirt",
                 "category":"APPAREL","quantity":1,"unitPrice":4499.00,"discount":0.00,"tax":500.00}]}'
```

`200 OK` with the order and the new `ETag`.

Errors: `404 ORDER_NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`, `409 ORDER_IMMUTABLE`,
`409 ORDER_HAS_EXCHANGES`, `409 VERSION_CONFLICT`, `422 VALIDATION_FAILED`,
`422 PAYMENT_AMOUNT_MISMATCH`.

## PATCH /orders/{orderId}

Applies a JSON Merge Patch (RFC 7396). `null` removes a member, an object is merged recursively, an
array replaces the whole array.

The patch may change: `externalReference`, `currency`, `orderStartDate`, `orderEndDate`,
`returnEndDate`, `returnCount`, `status`, `customerDetails`, `paymentDetails`, `items` and, inside an
item, `quantity`, `exchangeable`, `returnable` and `specifications`.

Rejected patches:

| Code | Reason |
| --- | --- |
| `422 IMMUTABLE_FIELD` | The patch touches a server-owned field (`orderId`, `createdAt`, `returnsUsed`, `version`, `deliveredAt`, `exchanges`, `createdBy`). |
| `422 UNKNOWN_ITEM_ID` | The patch references an item that does not exist. |
| `409 ORDER_HAS_EXCHANGES` | The patch removes an item that took part in an exchange, or lowers its quantity below the exchanged quantity. |
| `400 MALFORMED_REQUEST` | The body is not a JSON object. |

```bash
curl -i -X PATCH http://localhost:8080/api/v1/orders/ORD-1765012841234-4821 \
  -H 'Content-Type: application/merge-patch+json' -H 'If-Match: "0"' \
  -d '{"customerDetails":{"phone":"+919811111111"}}'
```

`200 OK` with the patched order and the new `ETag`.

## POST /orders/{orderId}/exchanges

Requests an exchange of one item.

Query parameter: `dryRun` (default `false`). A dry run answers `200` with the status `PREVIEW` and
persists nothing.

Request headers: `Idempotency-Key` (optional), `X-Caller-Service` (optional).

| Field | Type | Required | Notes |
| --- | --- | --- | --- |
| `originalItemId` | string | yes | The item to exchange. |
| `quantity` | integer | yes | How many units. |
| `reasonCode` | string | yes | For example `SIZE_MISMATCH`. |
| `reasonText` | string | no | Free text, max 512 characters. |
| `newItem` | object | yes | The replacement item, same shape as an order item. |
| `paymentDetails` | object | no | The payment for the price difference. |

```bash
curl -i -X POST "http://localhost:8080/api/v1/orders/ORD-1765012841234-4821/exchanges?dryRun=true" \
  -H 'Content-Type: application/json' \
  -d '{"originalItemId":"ITM-1","quantity":1,"reasonCode":"SIZE_MISMATCH","reasonText":"Too tight",
       "newItem":{"productId":"P-101","sku":"TSHIRT-BLK-L","name":"Cotton T-Shirt (L)",
                  "category":"APPAREL","quantity":1,"unitPrice":4799.00,"discount":0.00,"tax":540.00},
       "paymentDetails":{"method":"UPI","amount":500.00,"currency":"INR","transactionRef":"TXN-88001"}}'
```

`200 OK` (dry run) or `201 Created`:

```json
{
  "exchangeId": "EXC-1765012845678-3310",
  "orderId": "ORD-1765012841234-4821",
  "status": "CONFIRMED",
  "originalItemValue": 4999.00,
  "newItemValue": 5339.00,
  "priceDifference": 340.00,
  "amountPaid": 500.00,
  "balance": { "direction": "REFUND_TO_CUSTOMER", "amount": 160.00, "currency": "INR" },
  "returnsUsed": 1,
  "returnsRemaining": 0
}
```

The balance direction is `NONE` (nothing to pay), `PAYABLE_BY_CUSTOMER` (the customer owes the
difference) or `REFUND_TO_CUSTOMER` (the customer paid too much).

Errors: `404 ORDER_NOT_FOUND`, `422 ORDER_NOT_DELIVERED`, `422 OUTSIDE_EXCHANGE_WINDOW`,
`422 EXCHANGE_LIMIT_REACHED`, `422 ITEM_NOT_EXCHANGEABLE`, `422 QUANTITY_EXCEEDS_AVAILABLE`,
`422 RE_EXCHANGE_NOT_ALLOWED`, `422 NEW_ITEM_NOT_SIMILAR`, `422 EXCHANGE_PAYMENT_INSUFFICIENT`,
`409 VERSION_CONFLICT`.

## GET /orders/{orderId}/exchanges

Lists the exchanges of an order.

```bash
curl http://localhost:8080/api/v1/orders/ORD-1765012841234-4821/exchanges
```

`200 OK`:

```json
[
  {
    "exchangeId": "EXC-1765012845678-3310",
    "originalItemId": "ITM-1",
    "quantity": 1,
    "reasonCode": "SIZE_MISMATCH",
    "reasonText": "Too tight",
    "priceDifference": 340.00,
    "amountPaid": 500.00,
    "balance": { "direction": "REFUND_TO_CUSTOMER", "amount": 160.00, "currency": "INR" },
    "status": "CONFIRMED",
    "createdAt": "2026-12-06T14:10:00Z"
  }
]
```

## Actuator

| Path | Purpose |
| --- | --- |
| `/actuator/health` | Overall health. |
| `/actuator/health/liveness` | Liveness probe. |
| `/actuator/health/readiness` | Readiness probe, includes the MongoDB check. |
| `/actuator/prometheus` | The metrics in the Prometheus format, including `orders.created`, `orders.exchanged` and `orders.rejected`. |
| `/api-docs` | The OpenAPI document (off by default in `prod`). |
| `/swagger-ui.html` | The Swagger UI (off by default in `prod`). |
