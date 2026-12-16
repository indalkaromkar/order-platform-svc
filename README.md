# order-platform-svc

A Spring Boot application Platform service for order management and order handling, entire journey flow from order creation to order being issued including the transaction phase.

This is the **v1** of the service: the order resource with its return and exchange rules, backed by
MongoDB, exposed as a REST API with problem documents, idempotency and optimistic locking.

---

## Table of contents

- [Prerequisites](#prerequisites)
- [Profiles](#profiles)
- [Environment variables](#environment-variables)
- [Running locally](#running-locally)
- [Running the tests](#running-the-tests)
- [API summary](#api-summary)
- [Error codes](#error-codes)
- [Configuration](#configuration)
- [Design decisions](#design-decisions)
- [Known limitations](#known-limitations)
- [Documentation](#documentation)

---

## Prerequisites

| Tool | Version | Notes |
| --- | --- | --- |
| JDK | 21 | The build targets Java 21; virtual threads are enabled. |
| Maven | 3.9+ | Only the wrapper is needed: `./mvnw` pins its own Maven. |
| MongoDB | 8.x | Only for running the service. The tests start their own instance. |
| Docker | any | Optional: `docker compose --profile app up --build` runs MongoDB and the service. |

Check the resolved versions in [`docs/DEPENDENCIES.md`](docs/DEPENDENCIES.md).

## Profiles

| Profile | File | MongoDB | Notes |
| --- | --- | --- | --- |
| `local` (default) | `application-local.yml` | `mongodb://localhost:27017/orderdb` | Imports `./.env` if present. Actuator details are shown, API docs are on. |
| `dev` | `application-dev.yml` | **required**, `MONGODB_URI` | Startup fails fast when the URI is missing. |
| `prod` | `application-prod.yml` | **required**, `MONGODB_URI` | JSON (ECS) logs, no API docs by default, health details hidden, indexes are **not** created at startup. |
| `test` | `src/test/resources/application-test.yml` | injected per test class | Random port, auto index creation on, API docs off. |

Select a profile with `SPRING_PROFILES_ACTIVE=dev`.

## Environment variables

| Variable | Default | Used for |
| --- | --- | --- |
| `MONGODB_URI` | `mongodb://localhost:27017/orderdb` (local only) | Full connection string, including credentials, database, `authSource`, TLS, pool size and timeouts. |
| `MONGODB_AUTO_INDEX_CREATION` | `false` | Creates the indexes at startup. Only for local/dev. |
| `SPRING_PROFILES_ACTIVE` | `local` | Active Spring profile. |
| `SERVER_PORT` | `8080` | HTTP port. |
| `ORDER_TIMEZONE` | `Asia/Kolkata` | Time zone used for "today" and for date-only business rules. |
| `ORDER_ID_PREFIX` | `ORD` | Prefix of a generated order id. |
| `ORDER_RETURN_WINDOW_DAYS` | `14` | Default `returnEndDate` = `orderEndDate` + N days. |
| `ORDER_RETURN_DEFAULT_MAX_COUNT` | `1` | Default `returnCount` when the client omits it. |
| `ORDER_EXCHANGE_ALLOW_RE_EXCHANGE` | `false` | Whether an item received through an exchange may be exchanged again. |
| `ORDER_PAYMENT_STRICT_AMOUNT_MATCH` | `true` | `paymentDetails.amount` must equal the computed order total. |
| `LOG_LEVEL_ROOT` | `INFO` | Root log level. |
| `LOG_LEVEL_APP` | `INFO` | Log level of `com.orderplatform`. |
| `MANAGEMENT_ENDPOINTS` | `health,info,metrics,prometheus` | Exposed actuator endpoints. |
| `MANAGEMENT_HEALTH_DETAILS` | `never` | `never`, `when-authorized` or `always`. |
| `SPRINGDOC_ENABLED` | `true` (`false` in prod) | `/api-docs` and `/swagger-ui.html`. |
| `LOG_STRUCTURED_FORMAT` | `ecs` (prod) | Console log format. |

Never commit a real `.env`. Copy [`.env.example`](.env.example) and adjust it.

## Running locally

**Option A - Docker Compose (MongoDB and the app):**

```bash
docker compose --profile app up --build
```

**Option B - local MongoDB and the app on the host:**

```bash
docker compose up -d mongo          # or any MongoDB 8.x on localhost:27017
cp .env.example .env                 # adjust MONGODB_URI if needed
./mvnw spring-boot:run
```

The service listens on `http://localhost:8080`, the API docs on
`http://localhost:8080/swagger-ui.html`, health on `/actuator/health`.

### Try it out

```bash
# create an order -> 201 + Location
curl -i -X POST http://localhost:8080/api/v1/orders \
  -H 'Content-Type: application/json' \
  -H 'X-Caller-Service: checkout-service' \
  -H 'Idempotency-Key: demo-create-001' \
  -d '{
    "externalReference": "CART-88231",
    "currency": "INR",
    "orderStartDate": "2026-12-06",
    "orderEndDate": "2026-12-12",
    "returnCount": 1,
    "customerDetails": { "customerId": "CUST-1001", "email": "asha@example.com" },
    "paymentDetails": {
      "method": "CARD", "status": "CAPTURED", "amount": 4999.00, "currency": "INR",
      "transactionRef": "TXN-77281"
    },
    "items": [{
      "productId": "P-100", "sku": "TSHIRT-BLK-M", "name": "Cotton T-Shirt", "category": "APPAREL",
      "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00
    }]
  }'
```

A ready-made file with a request for **every** endpoint is in [`api.http`](api.http)
(IntelliJ HTTP client / VS Code REST Client).

## Running the tests

```bash
./mvnw verify
```

`verify` runs the unit, slice and integration tests, then the JaCoCo check (>= 85 % line coverage
on the `domain` and `service` packages). The integration tests start their own MongoDB instance, so
neither Docker nor a running MongoDB is needed.

## API summary

Base path `/api/v1`. Errors are RFC 9457 problem documents (`application/problem+json`).

| Method | Path | Purpose | Success |
| --- | --- | --- | --- |
| `POST` | `/orders` | Create an order | `201` + `Location` |
| `GET` | `/orders/{orderId}` | Read an order | `200` + `ETag: "<version>"` |
| `GET` | `/orders` | Search orders (`customerId`, `status`, `from`, `to`, `externalReference`, pageable) | `200` paged |
| `PUT` | `/orders/{orderId}` | Replace an order | `200` + `ETag` |
| `PATCH` | `/orders/{orderId}` | JSON Merge Patch (RFC 7396) | `200` + `ETag` |
| `POST` | `/orders/{orderId}/exchanges?dryRun=true` | Preview an exchange | `200`, nothing persisted |
| `POST` | `/orders/{orderId}/exchanges` | Request an exchange | `201` |
| `GET` | `/orders/{orderId}/exchanges` | List the exchanges of an order | `200` |

Request headers: `Idempotency-Key` (create and exchange), `If-Match` (replace and patch),
`X-Caller-Service` (audit), `X-Request-Id` (correlation; generated when absent).

Full reference with request and response bodies: [`docs/API.md`](docs/API.md), the path of every
request through the classes: [`docs/API-FLOW.md`](docs/API-FLOW.md), machine readable
[`docs/openapi.json`](docs/openapi.json).

### curl for every endpoint

```bash
BASE=http://localhost:8080/api/v1
ORDER_ID=ORD-REPLACE-ME

# GET /orders/{orderId}
curl -i "$BASE/orders/$ORDER_ID" -H 'X-Caller-Service: storefront'

# GET /orders (search)
curl "$BASE/orders?customerId=CUST-1001&status=CREATED&page=0&size=20&sort=createdAt,desc"

# PUT /orders/{orderId}   (If-Match carries the ETag of the last read)
curl -i -X PUT "$BASE/orders/$ORDER_ID" \
  -H 'Content-Type: application/json' -H 'If-Match: "3"' \
  -d '{"externalReference":"CART-88231","currency":"INR","orderStartDate":"2026-12-06",
       "orderEndDate":"2026-12-12","returnCount":1,
       "customerDetails":{"customerId":"CUST-1001"},
       "items":[{"itemId":"ITM-1","productId":"P-100","sku":"TSHIRT-BLK-M","name":"Cotton T-Shirt",
                 "category":"APPAREL","quantity":1,"unitPrice":4499.00,"discount":0.00,"tax":500.00}]}'

# PATCH /orders/{orderId}
curl -i -X PATCH "$BASE/orders/$ORDER_ID" \
  -H 'Content-Type: application/merge-patch+json' -H 'If-Match: "3"' \
  -d '{"customerDetails":{"phone":"+919811111111"}}'

# POST /orders/{orderId}/exchanges?dryRun=true
curl -i -X POST "$BASE/orders/$ORDER_ID/exchanges?dryRun=true" \
  -H 'Content-Type: application/json' \
  -d '{"originalItemId":"ITM-1","quantity":1,"reasonCode":"SIZE_MISMATCH",
       "newItem":{"productId":"P-101","sku":"TSHIRT-BLK-L","name":"Cotton T-Shirt (L)",
                  "category":"APPAREL","quantity":1,"unitPrice":4799.00,"discount":0.00,"tax":540.00},
       "paymentDetails":{"method":"UPI","amount":500.00,"currency":"INR","transactionRef":"TXN-88001"}}'

# POST /orders/{orderId}/exchanges
curl -i -X POST "$BASE/orders/$ORDER_ID/exchanges" \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-exchange-001' \
  -d '{"originalItemId":"ITM-1","quantity":1,"reasonCode":"SIZE_MISMATCH",
       "newItem":{"productId":"P-101","sku":"TSHIRT-BLK-L","name":"Cotton T-Shirt (L)",
                  "category":"APPAREL","quantity":1,"unitPrice":4799.00,"discount":0.00,"tax":540.00},
       "paymentDetails":{"method":"UPI","amount":500.00,"currency":"INR","transactionRef":"TXN-88001"}}'

# GET /orders/{orderId}/exchanges
curl "$BASE/orders/$ORDER_ID/exchanges"
```

## Error codes

| Status | Code | Meaning |
| --- | --- | --- |
| 400 | `MALFORMED_REQUEST` | Body is not valid JSON or carries unknown properties. |
| 400 | `BAD_REQUEST` | A query or header parameter is missing or has the wrong type. |
| 404 | `ORDER_NOT_FOUND` | No such order. |
| 409 | `INVALID_STATUS_TRANSITION` | The requested status change is not allowed. |
| 409 | `ORDER_IMMUTABLE` | A cancelled or closed order cannot be changed. |
| 409 | `ORDER_HAS_EXCHANGES` | An item involved in an exchange cannot be removed or reduced. |
| 409 | `VERSION_CONFLICT` | The `If-Match` version is stale. |
| 409 | `EXCHANGE_LIMIT_REACHED` | No return/exchange action is left. |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | The content type is not supported. |
| 422 | `VALIDATION_FAILED` | Bean validation failed; see `violations[]`. |
| 422 | `RETURN_START_DATE_MISMATCH` | The client sent a `returnStartDate` that the server derived differently. |
| 422 | `PAYMENT_AMOUNT_MISMATCH` | The payment amount does not match the computed total. |
| 422 | `IMMUTABLE_FIELD` | A patch tried to change a server-owned field. |
| 422 | `UNKNOWN_ITEM_ID` | A patch referenced an item that does not exist. |
| 422 | `ORDER_NOT_DELIVERED` | Only delivered orders can be exchanged. |
| 422 | `OUTSIDE_EXCHANGE_WINDOW` | The exchange window is closed. |
| 422 | `ITEM_NOT_EXCHANGEABLE` | The item is marked as not exchangeable. |
| 422 | `QUANTITY_EXCEEDS_AVAILABLE` | More units were requested than are available. |
| 422 | `RE_EXCHANGE_NOT_ALLOWED` | The item already came from an exchange. |
| 422 | `NEW_ITEM_NOT_SIMILAR` | The replacement differs in more than the allowed variant keys. |
| 422 | `EXCHANGE_PAYMENT_INSUFFICIENT` | The payment does not cover the price difference; `outstandingAmount` is returned. |

Every problem document carries `type`, `title`, `status`, `detail`, `instance`, `code` and
`requestId`, and 422 answers additionally carry `violations[]` with `field`, `code` and `message`.

## Configuration

Business rules live under the `order.*` namespace and are bound to validated `@ConfigurationProperties`
records:

| Property | Record |
| --- | --- |
| `order.timezone`, `order.id.prefix`, `order.payment.strict-amount-match` | `OrderProperties` |
| `order.return.window-days`, `order.return.default-max-count` | `OrderReturnProperties` |
| `order.exchange.allow-re-exchange`, `order.exchange.variant-keys` | `OrderExchangeProperties` |

`return` and `exchange` are separate records because `return` is a Java keyword and cannot be a
record component name.

## Design decisions

- **Money is `BigDecimal` everywhere**, scale 2, `HALF_UP`, never `double`. In MongoDB it is stored
  as BSON `Decimal128`, so it stays numeric and can be aggregated on the server.
- **Dates are stored as ISO `yyyy-MM-dd` strings.** The default Spring Data conversion goes through
  `java.util.Date` and therefore depends on the JVM time zone; storing the literal date removes
  that dependency. A test reads dates back under a non-UTC JVM zone.
- **One price calculator.** Every amount in the system is produced by `PriceCalculator`, so the
  rounding rule is defined once.
- **The server owns the return window.** `returnStartDate` is always `orderEndDate + 1` day and
  `returnEndDate` is either the client value or `orderEndDate + order.return.window-days`. A
  mismatch is rejected instead of being silently corrected.
- **`returnCount` is the number of allowed actions**, `returnsUsed` is what the server has already
  consumed. An exchange is one action.
- **No multi-document transactions.** A standalone MongoDB does not support them. An exchange is one
  atomic `findAndModify` guarded by `@Version`, so two concurrent exchanges cannot both pass the
  limit; the loser gets `409`.
- **Optimistic locking** with `@Version` and the `If-Match` header. The `ETag` of a read is the
  version to send back.
- **Idempotency** through a dedicated `idempotency_keys` collection with a 24 h TTL index and a
  unique key on the idempotency key.
- **The patch endpoint implements RFC 7396 by hand** instead of relying on a library, so the merge
  semantics, the item handling and the immutable-field rules are explicit and testable.
- **All failures leave through one `GlobalExceptionHandler`**, which never leaks a stack trace or a
  MongoDB internal message.
- **No Spring Security in v1.** The service is internal and runs behind the cluster network. The
  seam for a future OAuth2 resource server is documented in
  [`docs/ASSUMPTIONS.md`](docs/ASSUMPTIONS.md).

## Known limitations

- The inventory client is a stub (`InMemoryInventoryClient`), clearly marked in the code. It always
  reports the item as available.
- The exchange window is derived from the **scheduled** order end date, not from the actual delivery
  date. An order created today therefore cannot be exchanged before its scheduled end date has
  passed.
- Re-exchanging an item that was received through an exchange is disabled by default
  (`order.exchange.allow-re-exchange`).
- No authentication or authorization: every caller can read and write every order.
- The service stores the payment token it is given. It is never logged (see `LoggingMasker`), but it
  is persisted in the order document.
- The API docs are disabled in `prod` by default; set `SPRINGDOC_ENABLED=true` to switch them on.

## Documentation

| File | Content |
| --- | --- |
| [`docs/API.md`](docs/API.md) | Endpoint reference with request and response bodies. |
| [`docs/API-FLOW.md`](docs/API-FLOW.md) | The API specification and the path of every request through the classes. |
| [`docs/openapi.json`](docs/openapi.json) | Exported OpenAPI 3.1 document. |
| [`docs/ASSUMPTIONS.md`](docs/ASSUMPTIONS.md) | Every assumption and every deviation from the specification. |
| [`docs/DEPENDENCIES.md`](docs/DEPENDENCIES.md) | Every dependency, why it is there and the resolved version. |
