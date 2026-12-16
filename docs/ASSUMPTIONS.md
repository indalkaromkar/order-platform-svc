# Assumptions and deviations

Every decision that was not fully determined by the specification is recorded here, together with the
reasoning and the place in the code where it is visible.

## 1. Business rules

### 1.1 `returnCount` is the number of allowed actions

`returnCount` on the request is the maximum number of return or exchange actions the customer is
entitled to. The server keeps the counter of what has already happened in `returnsUsed`, which is
server-managed and never taken from the client. One exchange consumes one action.

*Why:* the specification names both fields but not their relation; the only consistent reading is
that one is the entitlement and the other the consumption.

*Where:* `Order.returnsUsed`, `ReturnWindowPolicy`, `ExchangeEligibilityPolicy`.

### 1.2 PATCH and PUT target `/orders/{orderId}`

A partial update and a full replace are both updates of an existing order, so both live under
`/api/v1/orders/{orderId}`. A collection-level `PATCH /orders` would need a target inside the
document and is not a standard REST shape.

*Where:* `OrderController#patch`, `OrderController#replace`.

### 1.3 The exchange endpoint is `POST /orders/{orderId}/exchanges`

The exchange is a sub-resource of the order. The preview uses the same path with the query
parameter `dryRun=true` and answers `200` with the status `PREVIEW`; the real exchange answers
`201`.

*Where:* `ExchangeController`.

### 1.4 An exchange that is not paid for is rejected, not parked

When the payment of an exchange does not cover the price difference, the request is rejected with
`422 EXCHANGE_PAYMENT_INSUFFICIENT`. The response carries `priceDifference` and
`outstandingAmount`. Nothing is persisted: no exchange record, no `returnsUsed` increment, no
change of the item.

*Why:* the alternative (a `PENDING` exchange that a payment callback later completes) introduces a
state machine, a callback endpoint and a reconciliation job, none of which are in scope for v1.

*Where:* `ExchangeService`, `ExchangeServiceTest`, `OrderLifecycleIntegrationTest`.

### 1.5 The return and exchange window is derived from the scheduled dates

The window opens the day after the **scheduled** `orderEndDate` and closes
`orderEndDate + order.return.window-days` days later, or the client supplied `returnEndDate`,
whichever is defined. The actual delivery date is not part of the window computation.

*Consequence:* an order that is created today and is scheduled to be delivered in six days cannot be
exchanged before its scheduled end date has passed, even if the parcel arrives earlier. This is
visible in the integration tests, which therefore seed a delivered order with an open window.

*Where:* `ReturnWindowPolicy`, `ExchangeEligibilityPolicy`.

### 1.6 An exchange does not change `totalAmount`

The money of an exchange is tracked in the `Exchange` record (original value, new value, price
difference, amount paid, balance) and in the `financialSummary` of the order. The `totalAmount` of
the order keeps the value of the original purchase, because the customer has not been charged a
different price for the order itself.

*Where:* `Order.financialSummary`, `Exchange`, `ExchangeResponse`.

### 1.7 Other business decisions

| Decision | Reason |
| --- | --- |
| `returnStartDate` is always `orderEndDate + 1` day and a client value that differs is rejected with `RETURN_START_DATE_MISMATCH` instead of being corrected. | The specification asks for a mismatch to be a validation error. |
| The default `returnEndDate` is `orderEndDate + 14` days (`order.return.window-days`). | 14 days is the common retail return window; the value is configurable. |
| The default `returnCount` is 1 (`order.return.default-max-count`). | One exchange per order is the conservative default. |
| The variant keys that may differ between the original and the replacement item are `size`, `color` and `fit`. | Declared in code as the default of `order.exchange.variant-keys`, so the shipped YAML stays unchanged and the rule is testable. |
| An item that was received through an exchange cannot be exchanged again (`RE_EXCHANGE_NOT_ALLOWED`). | The specification lists the code; the flag `order.exchange.allow-re-exchange` exists for the opposite decision. |
| The payment amount must equal the computed order total (`PAYMENT_AMOUNT_MISMATCH`) while the strict check is on (`order.payment.strict-amount-match`). | The specification calls for a strict match, but also for a switch to turn it off. |
| `totalAmount` is the sum of the item line values; a line value is `(unitPrice - discount) * quantity + tax`. | The specification names the server-computed totals and the exchange formula; this is the formula that makes both consistent. |
| The order id is `ORD-<epoch millis>-<random>` and the id is also the MongoDB `_id`. | A readable id that sorts by creation time and needs no extra unique index. |
| The status machine allows `DELIVERED -> CLOSED` and treats `CANCELLED` and `CLOSED` as final. | The specification names `CLOSED` as a target state and requires the two states to be immutable. |
| The exchange similarity check compares the `specifications` maps of both items and tolerates differences in the variant keys only. | "Similar" needs an objective definition; the variant keys are the natural reading of "the same product in a different size". |

## 2. API surface

| Decision | Reason |
| --- | --- |
| The base path is `/api/v1` and the search endpoint is `GET /api/v1/orders`. | The specification names the base path and a paged search endpoint. |
| The `ETag` is `"<version>"` and the version is the Spring Data `@Version` value. | The specification asks for `ETag: "<version>"` and for `If-Match` to drive optimistic locking. |
| The `Location` header of a create points at `/api/v1/orders/{orderId}`. | The natural URI of the new resource. |
| Errors are RFC 9457 problem documents with the extra properties `code`, `requestId` and, for 422, `violations[]`. | The specification asks for problem details and a `violations[]` array with `field`, `code` and `message`. |
| `X-Request-Id` is generated when the client does not send one, and it is put in the MDC. | Correlation across the log; the value is returned in the `requestId` property of a problem document. |
| A PATCH accepts `application/merge-patch+json` and, as a convenience, `application/json`. | RFC 7396 defines the media type; the convenience keeps simple clients working. |
| The search endpoint accepts `customerId`, `status`, `from`, `to`, `externalReference` and the usual pageable parameters. | The specification names a search over customer, status, date range and external reference. |
| Unknown JSON properties are rejected with `400 MALFORMED_REQUEST`. | The specification asks for unknown properties to be rejected. |

## 3. Storage

| Decision | Reason |
| --- | --- |
| `BigDecimal` is stored as BSON `Decimal128`. | Required by the specification so the money stays numeric. |
| `LocalDate` is stored as an ISO `yyyy-MM-dd` string. | Required by the specification; the default conversion is time-zone dependent. |
| The unique index on `externalReference` is sparse. | An order without an external reference must not collide with another one. |
| The TTL index on `idempotency_keys` is 24 hours. | The specification names 24 h. |
| `auto-index-creation` is off in `prod` and on in `local`, `dev` and `test`. | Index creation in production belongs to a reviewed migration. |
| The `orders` collection uses `_id = orderId`. | One unique key, no second index needed for the primary lookup. |
| No multi-document transaction is used; an exchange is one `findAndModify` guarded by `@Version`. | A standalone MongoDB does not support transactions, and the version guard already makes the update atomic. |

## 4. Technology choices

| Decision | Reason |
| --- | --- |
| **Lombok is used** (`@Data`, `@Builder`, `@NoArgsConstructor`, `@AllArgsConstructor`). | Explicit instruction from the requester, replacing the "Lombok not used" line of the specification. It removes the boilerplate of the value objects. |
| Spring Boot **4.1.3**, Spring Framework 7, Java 21. | The versions named in the specification. |
| Jackson **3** (`tools.jackson.*`). | The specification requires Jackson 3 and forbids a fallback to Jackson 2. The annotations stay `com.fasterxml.jackson.annotation`. |
| MapStruct 1.6.3 with `lombok-mapstruct-binding` 0.2.0 and `unmappedTargetPolicy = ERROR`. | The specification requires MapStruct; the binding makes the Lombok builder visible to the generated mapper. |
| springdoc-openapi 3.2.1. | The springdoc line that supports Boot 4 and Jackson 3. |
| The connection property is `spring.mongodb.uri` and the index property is `spring.data.mongodb.auto-index-creation`. | Boot 4 moved the connection properties from `spring.data.mongodb.*` to `spring.mongodb.*`; both keys were checked against the configuration metadata of the resolved Boot version. |
| `order.return.*` and `order.exchange.*` are bound by separate records. | `return` is a Java keyword and cannot be a record component name. |
| The variant keys default is declared in the record (`@DefaultValue`) and not in the YAML. | The shipped YAML files stay exactly as the specification wrote them. |
| No Spring Security in v1. | The specification says so. **Seam:** the authentication check belongs in a filter in front of the controllers; the `X-Caller-Service` header is already read into the audit field `createdBy`, and the request id filter (`RequestIdFilter`) is the natural place for the JWT validation once an OAuth2 resource server is added. |
| The inventory client is a stub. | The only stub the specification allows; it is marked as such in `InMemoryInventoryClient`. |

## 5. Deviations from the specification

### 5.1 The integration tests do not use Testcontainers

The specification asks for Testcontainers 2.x with a MongoDB container. The tests instead start a
real `mongod`:

- `EmbeddedMongo` looks for a MongoDB installation on the machine (`LocalMongo`) and starts it as a
  child process on a free port;
- when no local installation is found it falls back to the flapdoodle embedded MongoDB
  (`de.flapdoodle.embed.mongo` 4.33.0), which downloads a `mongod` binary.

*Why:* the machine this repository was built on runs Windows with Application Control, which blocks
the downloaded binary from starting, and Docker is not available. The same code runs unchanged on a
machine with Docker or a normal Linux CI runner.

*How to apply:* when Docker is available, replace `EmbeddedMongo` with a Testcontainers
`MongoDBContainer`; the connection string is already injected through a `DynamicPropertySource`, so
only the string changes.

### 5.2 Docker images are not built in this environment

The `Dockerfile` and `docker-compose.yml` are part of the repository, but no image was built or
pushed here: the environment has no Docker daemon and the requester asked not to deploy.

### 5.3 The connection string is validated with a guard

Boot's Mongo autoconfiguration reports a missing or malformed URI with an opaque driver message
("The connection string is invalid..."). `MongoConfig.MongoUriGuard` validates
`spring.mongodb.uri` while the client is built and fails the startup with
`MONGODB_URI is not set to a valid MongoDB connection string...`, so the operator knows which
variable is missing. `ProdProfileStartupTest` asserts this.

### 5.4 The business configuration has its own environment variables

The specification's Appendix A files do not mention environment variables for the business rules.
Each `order.*` property got one, so a deployment can change the return window or the payment strictness
without a new image: `ORDER_TIMEZONE`, `ORDER_ID_PREFIX`, `ORDER_RETURN_WINDOW_DAYS`,
`ORDER_RETURN_DEFAULT_MAX_COUNT`, `ORDER_EXCHANGE_ALLOW_RE_EXCHANGE`,
`ORDER_PAYMENT_STRICT_AMOUNT_MATCH`.

### 5.5 A patch re-derives the return window

When a patch changes `orderEndDate`, the server re-derives `returnStartDate` and, unless the patch
carries an explicit `returnEndDate`, the default `returnEndDate` as well. A patch that changes
`orderEndDate` alone therefore cannot leave a stale return window behind.

### 5.6 The prod profile keeps the API docs off by default

`SPRINGDOC_ENABLED` defaults to `false` in `prod` and to `true` elsewhere.

### 5.7 Log masking is applied to the values that are logged

`LoggingMasker` masks email addresses, phone numbers, payment tokens, card numbers and addresses.
The masks are applied to the values that are written to the log; the order document itself keeps the
values the client sent, because the service has to be able to answer with them.

## 6. What could not be verified here

| Item | Why |
| --- | --- |
| The Docker image build and `docker compose --profile app up` | No Docker daemon in this environment. |
| Testcontainers itself | Same reason; the embedded/local `mongod` is used instead. |
| The flapdoodle fallback path | Windows Application Control blocks the downloaded binary here; the code path exists but could not be exercised. |
| A dependency CVE scan | No vulnerability scanner was available in the environment; the resolved versions are documented in `docs/DEPENDENCIES.md`. |
