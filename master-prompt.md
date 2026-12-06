# MASTER PROMPT: build `order-platform-svc` (Order Management Service)

> Paste everything below into Claude Code, run from the root of the cloned repo
> `https://github.com/indalkaromkar/order-platform-svc` (it currently contains only `.gitignore` and `README.md`).

---

## 0. Role and working style

You are a senior Java/Spring backend engineer. Build a production-quality **Order Management microservice** end to end: code, configuration, tests, Docker setup and docs.

Work rules:
- Work in the phases of section 12. After each phase run `./mvnw verify` and fix everything before moving on. Commit after every phase on branch `feature/order-service-v1` (conventional commits). Do not push and do not touch `main` unless I ask.
- **Never guess versions, artifact names or property keys.** Spring Boot 4 renamed many starters and properties. Resolve them from the Spring Boot 4.1.3 dependency management (BOM), the Spring Boot 4.1 reference docs, the configuration metadata inside the Boot jars, and Maven Central. When a library is not managed by the Boot BOM, pick the latest stable release that supports Spring Boot 4 / Spring Framework 7.
- Ask me a question only when you are truly blocked. Otherwise take the most reasonable reading, and record every assumption in `docs/ASSUMPTIONS.md`.
- No placeholder implementations for core logic (create, update, patch, exchange, validation, money maths). The only permitted stub is the inventory client (section 7.6), and it must be clearly marked.
- Never commit secrets. Never log full request bodies, payment tokens or PII.

## 1. Mission

Create a Spring Boot service that other microservices call over REST to manage orders:

1. **Create order** (POST) returns a unique `orderId`; the order is stored as one MongoDB document keyed by that id.
2. **Update order, full replace** (PUT).
3. **Update order, partial** (PATCH) on the same `/orders` resource: patch only the sections that changed (`customerDetails`, `paymentDetails`, `items` with their specifications and vendor details, dates, status, ...).
4. **Exchange** (POST): the caller supplies the previous `orderId` plus the details of a similar replacement item. The service validates internally whether an exchange is allowed, settles the price difference with payment details, and returns any leftover balance in the response.
5. Supporting reads: get by id, search/list with pagination, list exchanges of an order.

## 2. Repo and environment context

- Repo root = project root (single-module Maven project). Keep the existing `README.md` (extend it) and `.gitignore` (append Java/Maven/IDE entries and `.env` if missing; do not overwrite).
- Group id `com.orderplatform`, artifact id `order-platform-svc`, base package `com.orderplatform.orderservice`.
- Local tooling to assume: JDK 21, Docker. Check with `java -version` and `docker --version` first; report what is missing.
- Prefer generating the skeleton from Spring Initializr (https://start.spring.io) with Boot 4.1.3. If Initializr does not yet accept 4.1.3, set the `spring-boot-starter-parent` to 4.1.3 manually and generate the Maven wrapper.

## 3. Tech stack (verify each item as described in section 0)

| Concern | Choice |
|---|---|
| Language | Java 21 (`<java.version>21</java.version>`, `--release 21`), virtual threads enabled |
| Framework | Spring Boot **4.1.3** (Spring Framework 7.x, Spring Data 2026.0.x, Jakarta EE 11) |
| Build | Maven with wrapper (`./mvnw`) |
| Web | `spring-boot-starter-webmvc` (Boot 4 name; do **not** use the deprecated "classic" starters) |
| Validation | `spring-boot-starter-validation` (Jakarta Bean Validation) |
| Persistence | `spring-boot-starter-data-mongodb`, MongoDB 8.x |
| JSON | **Jackson 3** (`tools.jackson.*` packages; annotations stay in `com.fasterxml.jackson.annotation`). Do not add `JavaTimeModule`; ISO-8601 is the default. Do not fall back to Jackson 2 unless a library forces it. |
| Mapping | MapStruct (latest stable), configured as an annotation processor |
| API docs | springdoc-openapi **3.x** (`springdoc-openapi-starter-webmvc-ui`), the line that supports Boot 4 |
| Ops | `spring-boot-starter-actuator` + `micrometer-registry-prometheus` |
| Config | `spring-boot-configuration-processor`, `@ConfigurationProperties` + `@Validated` |
| Tests | `spring-boot-starter-test`, the Boot 4 slice test starters (e.g. `spring-boot-starter-webmvc-test`, plus the data-mongodb test starter if it exists), Testcontainers 2.x (`testcontainers-mongodb`, `testcontainers-junit-jupiter`, `spring-boot-testcontainers`), JaCoCo |
| Not used | Lombok (use records and plain classes), Spring Security in v1 (see section 10.5) |

Add a `docs/DEPENDENCIES.md` listing each dependency, why it is there, and the resolved version.

## 4. Project structure

```
order-platform-svc/
├── pom.xml  · mvnw · .mvn/
├── Dockerfile                      # multi-stage, eclipse-temurin:21, non-root, layered jar
├── docker-compose.yml              # provided in Appendix A
├── .env.example                    # provided in Appendix A (real .env is git-ignored)
├── .github/workflows/ci.yml        # build + test on JDK 21
├── docs/                           # ASSUMPTIONS.md, DEPENDENCIES.md, API.md, openapi.json
├── mongo/                          # optional: index migration script (mongosh) used in prod
└── src/
    ├── main/java/com/orderplatform/orderservice/
    │   ├── OrderPlatformSvcApplication.java
    │   ├── config/        # OrderProperties, MongoConfig (converters, auditing), ClockConfig, OpenApiConfig, WebConfig
    │   ├── api/
    │   │   ├── controller/    # OrderController, ExchangeController
    │   │   ├── dto/request/   # CreateOrderRequest, ReplaceOrderRequest, ExchangeRequest, ...
    │   │   ├── dto/response/  # OrderResponse, CreateOrderResponse, ExchangeResponse, Page wrapper
    │   │   ├── mapper/        # MapStruct mappers
    │   │   └── error/         # GlobalExceptionHandler (RFC 9457 ProblemDetail), error codes
    │   ├── domain/
    │   │   ├── model/         # Order, CustomerDetails, PaymentDetails, OrderItem, VendorDetails, Exchange, enums
    │   │   └── policy/        # ReturnWindowPolicy, ExchangeEligibilityPolicy, OrderStatusTransitions, PriceCalculator
    │   ├── service/       # OrderService, OrderPatchService, ExchangeService, OrderIdGenerator, IdempotencyService
    │   ├── repository/    # OrderRepository (+ custom fragment for atomic updates and search)
    │   ├── client/        # InventoryClient (interface + clearly-marked in-memory stub)
    │   └── exception/     # domain exceptions mapped by GlobalExceptionHandler
    ├── main/resources/    # application.yml, application-{local,dev,prod}.yml  (Appendix A)
    └── test/              # unit, slice and Testcontainers integration tests; application-test.yml
```

## 5. Domain model (MongoDB collection `orders`)

All money is `BigDecimal` (scale 2, `RoundingMode.HALF_UP`) with an ISO-4217 `currency`. Dates are `LocalDate`; timestamps are `Instant` (UTC).

**Order** (`@Document("orders")`, `@Id String orderId`)
- `orderId`: server-generated, format `{prefix}-{yyyyMMdd}-{10 random Crockford-base32 chars}` (default prefix `ORD`). Retry generation on duplicate-key.
- `version` (`@Version Long`), `createdAt`, `updatedAt`, `createdBy` (from `X-Caller-Service` header if present).
- `status`: `CREATED, CONFIRMED, SHIPPED, DELIVERED, CANCELLED, CLOSED`; plus `deliveredAt` (set when status becomes DELIVERED).
- `externalReference` (optional, caller's cart/ref id), `currency`.
- `customerDetails`: `customerId` (required), `firstName`, `lastName`, `email`, `phone`, `billingAddress`, `shippingAddress` (line1, line2, city, state, postalCode, country).
- `paymentDetails`: `method` (CARD, UPI, NET_BANKING, WALLET, COD), `status` (PENDING, AUTHORIZED, CAPTURED, FAILED, PARTIALLY_REFUNDED, REFUNDED), `amount`, `currency`, `transactionRef`, `paymentToken`, `cardBrand`, `cardLast4`, `paidAt`. **Never store PAN, CVV or full UPI/bank credentials**; only tokens and masked values.
- `items[]`: `itemId` (server-assigned `ITM-1`, `ITM-2`... if absent, unique within the order), `productId`, `sku`, `name`, `category`, `quantity` (>=1), `unitPrice`, `discount` (line-level), `tax` (line-level), `exchangeable` (default true), `returnable` (default true), `exchangedQuantity` (server-managed), `source` (`ORDER` | `EXCHANGE`), `specifications` (free-form `Map<String,Object>`, e.g. colour/size/model), `vendorDetails` (`vendorId`, `vendorName`, `vendorSku`, `contactEmail`, `fulfilmentCenter`).
- Schedule: `orderStartDate`, `orderEndDate` (the delivery window), `returnStartDate`, `returnEndDate`, `returnCount`.
  - `returnStartDate` = `orderEndDate + 1 day` (always derived by the server).
  - `returnEndDate` = client value if given (must be >= `returnStartDate`), else `orderEndDate + order.return.window-days`.
  - `returnCount` = **maximum number of return/exchange actions permitted for this order** (0 = none allowed; default `order.return.default-max-count`). `returnsUsed` is server-managed and starts at 0. (Recorded as an assumption; see section 14.)
- Server-computed `totalAmount` = sum over items of `quantity * unitPrice - discount + tax`.
- `financialSummary` (server-managed): `orderTotal`, `amountPaid`, `refundDue`, `amountOutstanding`.
- `exchanges[]`: embedded `Exchange` records (section 7.6). Keep the array bounded by `returnCount`.

## 6. API contract

Base path `/api/v1`. JSON everywhere; errors use RFC 9457 `application/problem+json`. Dates `yyyy-MM-dd`, timestamps ISO-8601 UTC.

| Method | Path | Purpose | Success |
|---|---|---|---|
| POST | `/orders` | create order | `201` + `Location` + `{orderId, status, totalAmount, currency, returnStartDate, returnEndDate, createdAt}` |
| GET | `/orders/{orderId}` | fetch full order | `200`, `ETag: "<version>"` |
| GET | `/orders` | search: `customerId`, `status`, `from`/`to` (createdAt), `page`, `size`, `sort` | `200` paged |
| PUT | `/orders/{orderId}` | replace all client-writable fields | `200` full order |
| PATCH | `/orders/{orderId}` | partial update (JSON Merge Patch) | `200` full order |
| POST | `/orders/{orderId}/exchanges` | request an exchange (`?dryRun=true` to preview) | `201` (`200` for dry run) |
| GET | `/orders/{orderId}/exchanges` | list exchanges | `200` |

Headers: `Idempotency-Key` (POST create and POST exchange), `If-Match` (optional on PUT/PATCH, compares `version`), `X-Request-Id` (echoed, generated if missing), `X-Caller-Service`.

### 6.1 Sample create request

```json
{
  "externalReference": "CART-88231",
  "currency": "INR",
  "orderStartDate": "2026-12-06",
  "orderEndDate": "2026-12-12",
  "returnStartDate": "2026-12-13",
  "returnEndDate": "2026-12-26",
  "returnCount": 1,
  "customerDetails": {
    "customerId": "CUST-1001",
    "firstName": "Asha", "lastName": "Patil",
    "email": "asha@example.com", "phone": "+919800000000",
    "billingAddress":  {"line1": "12 MG Road", "city": "Pune", "state": "MH", "postalCode": "411001", "country": "IN"},
    "shippingAddress": {"line1": "12 MG Road", "city": "Pune", "state": "MH", "postalCode": "411001", "country": "IN"}
  },
  "paymentDetails": {
    "method": "CARD", "status": "CAPTURED", "amount": 4999.00, "currency": "INR",
    "transactionRef": "TXN-77281", "paymentToken": "tok_abc123", "cardBrand": "VISA", "cardLast4": "4242",
    "paidAt": "2026-12-05T10:15:00Z"
  },
  "items": [
    {
      "productId": "P-100", "sku": "TSHIRT-BLK-M", "name": "Cotton T-Shirt", "category": "APPAREL",
      "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00,
      "exchangeable": true, "returnable": true,
      "specifications": {"color": "black", "size": "M", "fit": "regular"},
      "vendorDetails": {"vendorId": "V-9", "vendorName": "Acme Textiles", "vendorSku": "AT-TS-BLK-M", "contactEmail": "ops@acme.example"}
    }
  ]
}
```

Response: `201 {"orderId": "ORD-20261205-7K3Q9XH2MA", "status": "CREATED", ...}`.

### 6.2 Sample PATCH (only the sections that change)

```http
PATCH /api/v1/orders/ORD-20261205-7K3Q9XH2MA
Content-Type: application/merge-patch+json

{
  "customerDetails": {"phone": "+919811111111", "shippingAddress": {"line1": "44 FC Road"}},
  "paymentDetails": {"status": "CAPTURED"},
  "items": [
    {"itemId": "ITM-1", "specifications": {"size": "L"}, "vendorDetails": {"fulfilmentCenter": "PNQ-2"}}
  ]
}
```

### 6.3 Sample exchange request / response

```json
{
  "originalItemId": "ITM-1",
  "quantity": 1,
  "reasonCode": "SIZE_MISMATCH",
  "reasonText": "Too tight",
  "newItem": {
    "productId": "P-101", "sku": "TSHIRT-BLK-L", "name": "Cotton T-Shirt (L)", "category": "APPAREL",
    "quantity": 1, "unitPrice": 4799.00, "discount": 0.00, "tax": 540.00,
    "specifications": {"color": "black", "size": "L", "fit": "regular"},
    "vendorDetails": {"vendorId": "V-9", "vendorName": "Acme Textiles", "vendorSku": "AT-TS-BLK-L"}
  },
  "paymentDetails": {"method": "UPI", "amount": 500.00, "currency": "INR", "transactionRef": "TXN-88001", "paymentToken": "tok_def456"}
}
```

```json
{
  "exchangeId": "EXC-20261213-4M8TQ1ZK0B",
  "orderId": "ORD-20261205-7K3Q9XH2MA",
  "status": "CONFIRMED",
  "originalItemValue": 4999.00,
  "newItemValue": 5339.00,
  "priceDifference": 340.00,
  "amountPaid": 500.00,
  "balance": {"amount": 160.00, "currency": "INR", "direction": "REFUND_TO_CUSTOMER"},
  "returnsUsed": 1,
  "returnsRemaining": 0
}
```

## 7. Business rules (implement exactly; each rule needs a unit test)

### 7.1 Create (POST)
- Bean Validation on every field plus cross-field rules, all reported together in one `422` problem response with a `violations[]` array (`field`, `code`, `message`).
- `orderStartDate <= orderEndDate`; `orderStartDate` not earlier than today in `order.timezone`.
- If the client sends `returnStartDate` and it is not `orderEndDate + 1 day` -> `422 RETURN_START_DATE_MISMATCH`. If absent, derive it.
- `returnEndDate >= returnStartDate`. `returnCount >= 0`.
- Compute item/order totals server-side; ignore any client-sent totals. If `order.payment.strict-amount-match` is true, `paymentDetails.amount` must equal the computed total (`422 PAYMENT_AMOUNT_MISMATCH`), and `paymentDetails.currency` must equal the order currency.
- Initial status `CREATED`. Generate `orderId` and `itemId`s. Persist, return `201`.
- Idempotent with `Idempotency-Key`: same key + same body returns the original response; same key + different body -> `409 IDEMPOTENCY_KEY_REUSED`.

### 7.2 Status lifecycle
Allowed transitions only: `CREATED -> CONFIRMED | CANCELLED`; `CONFIRMED -> SHIPPED | CANCELLED`; `SHIPPED -> DELIVERED`; `DELIVERED -> CLOSED`. Anything else -> `409 INVALID_STATUS_TRANSITION`. Status may be changed through PUT or PATCH and is checked against this table; setting `DELIVERED` also sets `deliveredAt`. `CANCELLED` and `CLOSED` orders are immutable (`409 ORDER_IMMUTABLE`).

### 7.3 Replace (PUT)
- Replaces every client-writable field with the request body (same shape as create; same validation).
- Preserved: `orderId`, `createdAt`, `createdBy`, `version`, `exchanges`, `returnsUsed`, `deliveredAt`, server-managed `exchangedQuantity`. Totals, `returnStartDate` and `financialSummary` are recomputed.
- Items referenced by an existing exchange cannot be removed or have `quantity` lowered below `exchangedQuantity` (`409 ORDER_HAS_EXCHANGES`).
- Optimistic locking: honour `If-Match`; otherwise rely on `@Version`; conflicts -> `409 VERSION_CONFLICT`.

### 7.4 Patch (PATCH, RFC 7396 JSON Merge Patch)
Algorithm (implement the recursive merge yourself; no Jackson-2-only patch library):
1. Load the order, convert it to a `JsonNode` tree (Jackson 3 `JsonMapper`).
2. Apply the patch: object members are merged recursively; `null` removes an optional member; scalars and other arrays replace.
3. **Extension for `items`:** the `items` array is merged by `itemId`. Each element must carry an existing `itemId` and is deep-merged into that item. Unknown `itemId` -> `422 UNKNOWN_ITEM_ID` (adding or removing items requires PUT). `"items": null` is rejected.
4. Reject patches that touch immutable fields (`orderId`, `createdAt`, `createdBy`, `version`, `returnStartDate`, `returnsUsed`, `exchanges`, `financialSummary`, `totalAmount`) with `422 IMMUTABLE_FIELD`.
5. Deserialize the merged tree back into the domain object with **unknown properties rejected**, so typos fail loudly.
6. Run full Bean Validation and all cross-field rules on the merged result, recompute derived fields (`returnStartDate`, totals), and enforce 7.2 and 7.3's exchange protections.
7. Save with optimistic locking. Return the full updated order.
Accept `application/merge-patch+json` and plain `application/json` for PATCH.

### 7.5 Money
Single `PriceCalculator`: `lineValue = quantity * unitPrice - discount + tax`; per-unit net price = `lineValue / quantity` rounded `HALF_UP` to 2 dp. Reject mixed currencies. Never use `double`.

### 7.6 Exchange
Eligibility is evaluated by an `ExchangeEligibilityPolicy` driven by `OrderProperties`. All failed checks are returned together as `422` with distinct codes:
1. Order exists (`404 ORDER_NOT_FOUND`) and status is `DELIVERED` (`ORDER_NOT_DELIVERED`).
2. Today (in `order.timezone`, via an injectable `Clock`) is within `[returnStartDate, returnEndDate]` (`OUTSIDE_EXCHANGE_WINDOW`). Keep this check in one method so the window basis can later switch to the actual `deliveredAt`.
3. `returnsUsed < returnCount` (`EXCHANGE_LIMIT_REACHED`).
4. `originalItemId` exists, `exchangeable == true`, requested `quantity <= quantity - exchangedQuantity` (`ITEM_NOT_EXCHANGEABLE`, `QUANTITY_EXCEEDS_AVAILABLE`).
5. Items with `source == EXCHANGE` cannot be exchanged again unless `order.exchange.allow-re-exchange` is true (`RE_EXCHANGE_NOT_ALLOWED`).
6. The new item is "similar" (`NEW_ITEM_NOT_SIMILAR`): same `category` (required); any specification key present on both the original and the new item must have the same value, except the "variant keys" that are allowed to differ (default `size`, `color`, `fit`; expose them as `order.exchange.variant-keys` in `OrderProperties` with this default in code, so the yml files in Appendix A stay unchanged); and the new item's currency equals the order currency.
7. The new item is available: call `InventoryClient.isAvailable(sku, quantity)`. Ship an in-memory stub that returns `true`, clearly marked `// STUB: replace with real inventory-service client`.

Financials:
```
originalItemValue = perUnitNet(originalItem) * quantity
newItemValue      = lineValue(newItem)
priceDifference   = newItemValue - originalItemValue          # >0 customer owes, <0 customer is owed
amountPaid        = paymentDetails.amount (0 if absent)
net               = priceDifference - amountPaid
balance           = net > 0  -> PAYABLE_BY_CUSTOMER (outstanding)
                    net < 0  -> REFUND_TO_CUSTOMER  (|net|)
                    net == 0 -> NONE
```
- If `balance.direction == PAYABLE_BY_CUSTOMER` -> reject with `422 EXCHANGE_PAYMENT_INSUFFICIENT` and include `outstandingAmount` and `priceDifference` in the problem body, so the caller can retry with the right amount. Nothing is persisted.
- If `paymentDetails` is supplied it must be valid (method, currency = order currency, amount > 0, transaction reference or token).
- `?dryRun=true` runs all checks and financials and returns the same response shape with `status: "PREVIEW"`, persisting nothing.

On success (single atomic update of the order document, guarded by `@Version`; **no multi-document transactions**):
- Append an `Exchange` (`exchangeId` = `EXC-{yyyyMMdd}-{10 base32}`, `originalItemId`, snapshot of the original item values, `newItem`, `reasonCode`, `reasonText`, `quantity`, `priceDifference`, `amountPaid`, `balance`, `paymentDetails`, `createdAt`, `status = CONFIRMED`).
- Increment `exchangedQuantity` on the original item; append the new item to `items` with `source = EXCHANGE`, `exchangeable = false` (unless re-exchange is allowed) and a fresh `itemId`.
- Increment `returnsUsed`; update `financialSummary` (`amountPaid += amountPaid`, `refundDue += refund amount`).
- Concurrent exchanges on the same order must not both succeed past the limit (test with parallel requests).
- Idempotent via `Idempotency-Key`.

## 8. Persistence (MongoDB)

- Indexes: unique on `_id` (orderId); compound `{customerDetails.customerId: 1, createdAt: -1}`; `{status: 1, orderEndDate: 1}`; `{externalReference: 1}` (sparse, unique when present). Declare them with `@CompoundIndex`/`@Indexed` for local/dev, and also provide `mongo/create-indexes.js` (mongosh) because prod runs with `auto-index-creation: false`.
- Idempotency: collection `idempotency_keys` (key, request hash, stored response, status code) with a TTL index (24 h).
- **BigDecimal:** register `MongoCustomConversions` so `BigDecimal` is stored as `Decimal128` (not the default String). Verify the exact API in the Spring Data MongoDB version managed by Boot 4.1.3.
- **LocalDate:** Spring Data's default `LocalDate` -> `Date` conversion depends on the JVM time zone and can shift dates by a day. Register explicit converters that store `LocalDate` as ISO `yyyy-MM-dd` strings, and add a test that round-trips a `LocalDate` while the JVM default zone is non-UTC.
- Enable auditing for `createdAt`/`updatedAt`. Use a custom repository fragment for atomic updates and the search query (`MongoTemplate`/`Criteria`).
- Do not rely on multi-document transactions (a standalone dev Mongo does not support them).

## 9. Configuration, environments and DB connection

The configuration files are **already written** and are in Appendix A. Create them exactly as given (adjusting only what verification in the next paragraph forces you to change):

- `src/main/resources/application.yml`, `application-local.yml`, `application-dev.yml`, `application-prod.yml`
- `.env.example` and `docker-compose.yml` in the repo root
- Add `.env` to `.gitignore`.

How it works:
- Every environment-specific value is an environment variable with a safe local default; **dev and prod have no default for `MONGODB_URI`**, so startup fails fast if it is missing.
- The MongoDB connection is a single `MONGODB_URI` (standalone, replica set, or Atlas `mongodb+srv`). Database name, `authSource`, TLS, pool size and timeouts go in the URI query string (examples in `.env.example`). Passwords must be URL-encoded.
- Profile selection: `SPRING_PROFILES_ACTIVE` (`local` is the default). The `local` profile imports `./.env` through `spring.config.import`, so the app and docker compose share one file.
- Business rules (`order.*`) are bound to a validated `OrderProperties` record.

**Verification you must do (property keys changed in Boot 4):**
1. Confirm in the Boot 4.1.3 configuration metadata that the connection key is `spring.mongodb.uri` and that `auto-index-creation` lives under `spring.data.mongodb`. If either differs, fix all four yml files and `docs/ASSUMPTIONS.md`.
2. A wrong key is silently ignored and the app would connect to `localhost`. Guard against that: log the resolved Mongo host and database (never credentials) at startup, and add an integration test that boots the app with `MONGODB_URI` pointing at a Testcontainers Mongo and asserts the connection really uses it.
3. Add a test that starts the context with the `prod` profile and no `MONGODB_URI` and asserts startup fails.
4. `src/test/resources/application-test.yml`: random port, `DynamicPropertySource`/`@ServiceConnection` for the container, auto-index creation on.
5. Create a `Dockerfile` so `docker compose --profile app up --build` works (the compose file already defines the service).
6. Expose a Mongo-backed readiness check (`/actuator/health/readiness` must go down when Mongo is unreachable).

## 10. Cross-cutting requirements

1. **Errors:** one `GlobalExceptionHandler` producing `ProblemDetail` with `type`, `title`, `status`, `detail`, `code`, `traceId`/`requestId`, and `violations[]` where relevant. Never leak stack traces or Mongo internals. Map: validation `422`, not found `404`, optimistic-lock and state conflicts `409`, malformed JSON / unknown fields `400`, unsupported media type `415`.
2. **Idempotency:** `IdempotencyService` as described in 7.1, 7.6 and section 8.
3. **Observability:** actuator health/info/metrics/prometheus; a servlet filter that sets `X-Request-Id` and puts it in the logging MDC; custom Micrometer counters (`orders.created`, `orders.exchanged`, `orders.rejected` tagged by reason); structured JSON logs in `prod` (already configured).
4. **Logging hygiene:** mask email, phone, `paymentToken`, `cardLast4` and addresses; log ids and outcomes, not payloads.
5. **Security:** v1 is an internal service behind the cluster network; add no Spring Security. Leave a documented seam (`docs/ASSUMPTIONS.md`) for OAuth2 resource-server JWT validation later, and validate `X-Caller-Service` only for auditing.
6. **OpenAPI:** annotate controllers; publish `/api-docs` and `/swagger-ui.html` (enabled in local/dev, off in prod by default); commit an exported `docs/openapi.json`.
7. **Graceful shutdown**, request size limit, and sensible Mongo timeouts via the URI.

## 11. Testing (target >= 85% line coverage on `service` and `domain`)

- **Unit:** `PriceCalculator`, `ReturnWindowPolicy`, `ExchangeEligibilityPolicy` (every rejection code and the happy path), `OrderStatusTransitions`, `OrderIdGenerator`, the merge-patch algorithm (nested merge, null removal, array-by-itemId merge, immutable-field rejection, unknown-field rejection).
- **Slice (`@WebMvcTest` with the Boot 4 package `org.springframework.boot.webmvc.test.autoconfigure`):** each endpoint's status codes, headers, validation and problem responses.
- **Integration (`@SpringBootTest` + Testcontainers `mongo:8.0`):** full flows: create -> get -> patch -> put -> deliver -> exchange (refund, exact, and insufficient-payment cases) -> list exchanges; idempotent retries; concurrent exchange race; BigDecimal Decimal128 round-trip; LocalDate zone round-trip; index creation; config verification tests from section 9.
- CI workflow runs `./mvnw verify` on JDK 21 with Docker available for Testcontainers and uploads the JaCoCo report.

## 12. Delivery phases

0. **Discovery:** inspect the repo and tooling; write `docs/ASSUMPTIONS.md` (start with the assumptions in section 14); resolve dependency names and versions; write `docs/DEPENDENCIES.md`.
1. **Skeleton:** Maven project, wrapper, application class, config files from Appendix A, `OrderProperties`, `docker-compose.yml`, `Dockerfile`, health endpoint test, Mongo connection test.
2. **Domain and persistence:** documents, converters, repository, indexes, `PriceCalculator`, id generators.
3. **Create and read:** POST/GET/search, validation, error handling, idempotency, unit + slice + integration tests.
4. **PUT and PATCH:** merge-patch engine, status transitions, optimistic locking, tests.
5. **Exchange:** eligibility policy, financials, atomic persistence, dry run, concurrency test.
6. **Hardening:** observability, OpenAPI export, logging masking, CI, README with `curl` examples for every endpoint, Postman/`.http` file.
7. **Final pass:** coverage check, dependency/CVE scan (`./mvnw` with a vulnerability plugin or OSV), clean `git status`, update README.

## 13. Definition of done

- `./mvnw verify` is green; coverage target met; no skipped tests.
- `docker compose up -d mongo && ./mvnw spring-boot:run` starts the app on the `local` profile and every endpoint works via the documented `curl` commands.
- `docker compose --profile app up --build` runs the whole stack.
- Starting with `prod` and no `MONGODB_URI` fails fast.
- README documents: prerequisites, profiles and environment variables (table), running locally, API summary with examples, design decisions, and known limitations.
- `docs/ASSUMPTIONS.md` lists every assumption and every deviation from this prompt.

## 14. Assumptions to record (and flag to me at the end)

1. `returnCount` means the **maximum** number of return/exchange actions allowed per order; usage is tracked server-side in `returnsUsed`.
2. PATCH and PUT target `/orders/{orderId}` (same resource as create, different HTTP method), not the collection URL.
3. The exchange endpoint is `POST /orders/{orderId}/exchanges`; the previous order id is the path variable.
4. Insufficient payment on an exchange is rejected (`422`) instead of leaving a pending exchange. A `PENDING_PAYMENT` state with a settlement endpoint is a possible later extension.
5. The return/exchange window is computed from the scheduled dates (`orderEndDate + 1 day`), not from the actual delivery date.
6. Exchange does not touch `totalAmount`; the money movement is tracked in `financialSummary` and in the `Exchange` record.

At the end, print a short summary: what was built, how to run it, test results and coverage, the assumptions above, and anything you could not verify.

---

# Appendix A: configuration files (create exactly as given)

### `src/main/resources/application.yml`

```yaml
# =============================================================================
# order-platform-svc - common configuration
# Environment-specific overrides live in application-{local,dev,prod}.yml.
# Every deployment-specific value is an environment variable with a safe LOCAL
# default. Prod removes those defaults (see application-prod.yml) so the app
# fails fast when something is missing.
# =============================================================================
spring:
  application:
    name: order-platform-svc
  profiles:
    default: local              # override with SPRING_PROFILES_ACTIVE=dev|prod
  threads:
    virtual:
      enabled: true             # JDK 21 virtual threads for request handling
  lifecycle:
    timeout-per-shutdown-phase: 30s

  # --- MongoDB connection -----------------------------------------------------
  # Single source of truth is MONGODB_URI (works for standalone, replica set and
  # Atlas / mongodb+srv). Put the database name, authSource, TLS, pool sizing and
  # timeouts in the URI query string - see .env.example for full examples.
  # NOTE: Spring Boot 4 moved connection properties from spring.data.mongodb.*
  # to spring.mongodb.*; verify against the 4.1.3 configuration metadata.
  mongodb:
    uri: ${MONGODB_URI:mongodb://localhost:27017/orderdb}

  # Spring Data specific (not connection) settings stay under spring.data.mongodb
  data:
    mongodb:
      auto-index-creation: ${MONGODB_AUTO_INDEX_CREATION:false}

server:
  port: ${SERVER_PORT:8080}
  shutdown: graceful
  compression:
    enabled: true

management:
  endpoints:
    web:
      exposure:
        include: ${MANAGEMENT_ENDPOINTS:health,info,metrics,prometheus}
  endpoint:
    health:
      probes:
        enabled: true           # /actuator/health/liveness and /readiness
      show-details: ${MANAGEMENT_HEALTH_DETAILS:never}

springdoc:
  api-docs:
    enabled: ${SPRINGDOC_ENABLED:true}
    path: /api-docs
  swagger-ui:
    enabled: ${SPRINGDOC_ENABLED:true}
    path: /swagger-ui.html

logging:
  level:
    root: ${LOG_LEVEL_ROOT:INFO}
    com.orderplatform: ${LOG_LEVEL_APP:INFO}

# --- Business configuration (bound to OrderProperties, prefix "order") --------
order:
  timezone: ${ORDER_TIMEZONE:Asia/Kolkata}
  id:
    prefix: ${ORDER_ID_PREFIX:ORD}
  return:
    window-days: ${ORDER_RETURN_WINDOW_DAYS:14}                 # default returnEndDate = orderEndDate + N days
    default-max-count: ${ORDER_RETURN_DEFAULT_MAX_COUNT:1}      # default for returnCount when client omits it
  exchange:
    allow-re-exchange: ${ORDER_EXCHANGE_ALLOW_RE_EXCHANGE:false} # may an item received via exchange be exchanged again?
  payment:
    strict-amount-match: ${ORDER_PAYMENT_STRICT_AMOUNT_MATCH:true} # paymentDetails.amount must equal computed order total
```

### `src/main/resources/application-local.yml`

```yaml
# Local developer machine. Run MongoDB with `docker compose up -d mongo`.
spring:
  config:
    # Load ./.env (KEY=VALUE lines) so the app picks up the same values docker compose uses.
    # "optional:" means the app still starts when .env does not exist.
    import: optional:file:./.env[.properties]
  data:
    mongodb:
      auto-index-creation: true   # convenient locally; prod creates indexes via migration

management:
  endpoints:
    web:
      exposure:
        include: "*"
  endpoint:
    health:
      show-details: always

logging:
  level:
    com.orderplatform: DEBUG
    org.springframework.data.mongodb.core.MongoTemplate: DEBUG   # logs executed queries
```

### `src/main/resources/application-dev.yml`

```yaml
# Shared development / integration environment.
# MONGODB_URI is REQUIRED here (no default): startup fails fast if it is not set.
spring:
  mongodb:
    uri: ${MONGODB_URI}
  data:
    mongodb:
      auto-index-creation: true

management:
  endpoint:
    health:
      show-details: when-authorized

logging:
  level:
    com.orderplatform: DEBUG
```

### `src/main/resources/application-prod.yml`

```yaml
# Production. No defaults for connection details or secrets: the app must fail
# fast if MONGODB_URI is missing instead of silently talking to localhost.
spring:
  mongodb:
    uri: ${MONGODB_URI}
  data:
    mongodb:
      auto-index-creation: false  # indexes are created by a reviewed migration, not at startup

management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
  endpoint:
    health:
      show-details: never

springdoc:
  api-docs:
    enabled: ${SPRINGDOC_ENABLED:false}
  swagger-ui:
    enabled: ${SPRINGDOC_ENABLED:false}

logging:
  structured:
    format:
      console: ${LOG_STRUCTURED_FORMAT:ecs}   # JSON logs for log aggregation
  level:
    root: ${LOG_LEVEL_ROOT:INFO}
    com.orderplatform: ${LOG_LEVEL_APP:INFO}
```

### `.env.example` (repo root; copy to `.env`, never commit `.env`)

```properties
# =============================================================================
# Copy this file to .env and adjust. NEVER commit .env (it is in .gitignore).
# Used by: docker compose (automatically) and the local profile
# (application-local.yml imports ./.env).
# =============================================================================

# --- Runtime ------------------------------------------------------------------
SPRING_PROFILES_ACTIVE=local
SERVER_PORT=8080

# --- MongoDB container (docker compose) -----------------------------------------
MONGO_ROOT_USERNAME=root
MONGO_ROOT_PASSWORD=change-me-locally
MONGO_DB_NAME=orderdb
MONGO_PORT=27017

# --- MongoDB connection used by the application -----------------------------------
# Local app -> compose container (root user lives in the admin database):
MONGODB_URI=mongodb://root:change-me-locally@localhost:27017/orderdb?authSource=admin

# Replica set with pool sizing, timeouts and TLS (typical dev/prod shape):
# MONGODB_URI=mongodb://orderapp:PASSWORD@mongo-1:27017,mongo-2:27017,mongo-3:27017/orderdb?replicaSet=rs0&authSource=admin&tls=true&retryWrites=true&w=majority&maxPoolSize=50&minPoolSize=5&maxIdleTimeMS=60000&connectTimeoutMS=3000&serverSelectionTimeoutMS=5000&socketTimeoutMS=10000

# MongoDB Atlas:
# MONGODB_URI=mongodb+srv://orderapp:PASSWORD@cluster0.xxxxx.mongodb.net/orderdb?retryWrites=true&w=majority&appName=order-platform-svc

# Special characters in the password must be URL-encoded: @ -> %40  : -> %3A  / -> %2F  % -> %25

MONGODB_AUTO_INDEX_CREATION=true

# --- Observability / docs ---------------------------------------------------------
LOG_LEVEL_ROOT=INFO
LOG_LEVEL_APP=DEBUG
MANAGEMENT_HEALTH_DETAILS=always
SPRINGDOC_ENABLED=true

# --- Business rules (bound to OrderProperties) -----------------------------------------
ORDER_TIMEZONE=Asia/Kolkata
ORDER_ID_PREFIX=ORD
ORDER_RETURN_WINDOW_DAYS=14
ORDER_RETURN_DEFAULT_MAX_COUNT=1
ORDER_EXCHANGE_ALLOW_RE_EXCHANGE=false
ORDER_PAYMENT_STRICT_AMOUNT_MATCH=true
```

### `docker-compose.yml` (repo root)

```yaml
# Local infrastructure for order-platform-svc.
#   docker compose up -d mongo              -> MongoDB only (run the app from your IDE / mvnw)
#   docker compose --profile app up -d --build  -> MongoDB + the service container (needs a Dockerfile)
# Variables come from ./.env (see .env.example); every one has a default below.
services:
  mongo:
    image: mongo:8.0
    container_name: order-platform-mongo
    restart: unless-stopped
    environment:
      MONGO_INITDB_ROOT_USERNAME: ${MONGO_ROOT_USERNAME:-root}
      MONGO_INITDB_ROOT_PASSWORD: ${MONGO_ROOT_PASSWORD:-change-me-locally}
      MONGO_INITDB_DATABASE: ${MONGO_DB_NAME:-orderdb}
    ports:
      - "${MONGO_PORT:-27017}:27017"
    volumes:
      - mongo-data:/data/db
    healthcheck:
      test: ["CMD", "mongosh", "--quiet", "--eval", "db.adminCommand('ping').ok"]
      interval: 10s
      timeout: 5s
      retries: 5
      start_period: 20s

  order-service:
    profiles: ["app"]
    build: .
    container_name: order-platform-svc
    depends_on:
      mongo:
        condition: service_healthy
    environment:
      SPRING_PROFILES_ACTIVE: ${SPRING_PROFILES_ACTIVE:-dev}
      # Inside the compose network the host is the service name "mongo", not localhost.
      MONGODB_URI: mongodb://${MONGO_ROOT_USERNAME:-root}:${MONGO_ROOT_PASSWORD:-change-me-locally}@mongo:27017/${MONGO_DB_NAME:-orderdb}?authSource=admin
    ports:
      - "${SERVER_PORT:-8080}:8080"

volumes:
  mongo-data:
```
