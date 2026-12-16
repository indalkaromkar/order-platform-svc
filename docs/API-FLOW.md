# API specification and class flow

This document is the contract of the service and the path every request takes through the code.
For each endpoint it lists the request, the response and the classes that are involved, in the
order in which they run.

The machine readable specification is [`openapi.json`](openapi.json) (OpenAPI 3.1, exported from a
running instance). The request and response reference is [`API.md`](API.md).

---

## 1. The layers

```
HTTP request
  │
  ├─ config/RequestIdFilter            request id, caller service, MDC
  ├─ config/JacksonConfig              strict deserialization (unknown properties are rejected)
  │
  ├─ api/controller/OrderController    the order endpoints
  ├─ api/controller/ExchangeController  the exchange endpoints
  │     │
  │     ├─ api/dto/request/*            the validated request bodies
  │     ├─ service/OrderService         create, read, search, replace
  │     ├─ service/OrderPatchService    merge patch
  │     ├─ service/ExchangeService      exchange and preview
  │     ├─ service/IdempotencyService   the replayable POSTs
  │     │     │
  │     │     ├─ domain/policy/*        the business rules (price, window, status, eligibility)
  │     │     ├─ client/InventoryClient the stock check (stubbed)
  │     │     ├─ service/OrderMetrics   the counters
  │     │     │
  │     │     └─ repository/*           MongoDB
  │     │           └─ config/MongoConfig  the conversions (Decimal128, ISO dates)
  │     │
  │     ├─ api/mapper/OrderMapper       DTO <-> domain (MapStruct)
  │     └─ api/error/GlobalExceptionHandler  the RFC 9457 answers
  │
  └─ api/util/LoggingMasker            masks what is written to the log
```

| Layer | Package | Rule |
| --- | --- | --- |
| Controllers | `api.controller` | No business logic. They bind, validate and map to a response entity. |
| DTOs | `api.dto.request` / `api.dto.response` | The shape of the wire. The request DTOs carry the Bean Validation annotations. |
| Mapper | `api.mapper` | MapStruct, generated at compile time, `unmappedTargetPolicy = ERROR`. |
| Services | `service` | The orchestration: validation, the rules, the persistence. |
| Policies | `domain.policy` | The pure business rules. No Spring, no I/O. |
| Model | `domain.model` | The persisted documents. |
| Repository | `repository` | Spring Data repositories plus one custom fragment for the atomic update. |
| Error | `api.error` | The single place where a failure becomes a response. |

---

## 2. Cross-cutting flow

Every request, whatever the endpoint, passes through these classes first.

| Step | Class | What happens |
| --- | --- | --- |
| 1 | `config/RequestIdFilter` | Reads or generates `X-Request-Id`, reads `X-Caller-Service`, puts both in the MDC through `service/RequestContext`, adds the request id to the response header and clears the MDC afterwards. |
| 2 | `config/JacksonConfig` | The `JsonMapper` refuses unknown properties (`FAIL_ON_UNKNOWN_PROPERTIES`) and writes ISO dates, so an unknown field in a body is a `400`. |
| 3 | `api/dto/request/*` | Bean Validation runs on the bound body. A failure becomes `MethodArgumentNotValidException` and is handled in `api/error/GlobalExceptionHandler`. |
| 4 | `api/controller/*` | The controller calls the service and wraps the result in a `ResponseEntity` with `Location` or `ETag`. |
| 5 | `api/error/GlobalExceptionHandler` | Every exception that escapes a service becomes an RFC 9457 problem document with `code` and `requestId`. |
| 6 | `api/util/LoggingMasker` | Anything that is logged goes through the masker first: emails, phone numbers, payment tokens, card numbers and addresses. |

The MongoDB side is configured in `config/MongoConfig`: `BigDecimal` is stored as `Decimal128`,
`LocalDate` as an ISO string, the auditing is enabled there and the connection string is validated
before the driver is built.

---

## 3. POST /api/v1/orders

**Request** (`api/dto/request/CreateOrderRequest`)

```json
{
  "externalReference": "CART-88231",
  "currency": "INR",
  "orderStartDate": "2026-12-06",
  "orderEndDate": "2026-12-12",
  "returnCount": 1,
  "customerDetails": { "customerId": "CUST-1001", "email": "asha@example.com" },
  "paymentDetails": { "method": "CARD", "status": "CAPTURED", "amount": 4999.00, "currency": "INR" },
  "items": [{ "productId": "P-100", "sku": "TSHIRT-BLK-M", "name": "Cotton T-Shirt",
              "category": "APPAREL", "quantity": 1, "unitPrice": 4499.00, "discount": 0.00, "tax": 500.00 }]
}
```

**Response** `201 Created`, `Location: /api/v1/orders/ORD-...`

```json
{ "orderId": "ORD-1765012841234-4821", "status": "CREATED", "totalAmount": 4999.00,
  "currency": "INR", "returnStartDate": "2026-12-13", "returnEndDate": "2026-12-26",
  "createdAt": "2026-12-06T14:00:00Z" }
```

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/OrderController#create` | Binds and validates the body, reads `Idempotency-Key`, calls the service, builds the `Location`. |
| 2 | `service/OrderService#create` | With a key: `service/IdempotencyService#hash` fingerprints the body, `#claim` reserves the key. A stored answer is replayed and the request is counted as `orders.rejected{reason=IDEMPOTENT_REPLAY}`. |
| 3 | `service/OrderService#doCreate` | Bean violations (`#beanViolations`) and cross field violations (`#crossFieldViolations`) are collected together, so the answer lists every problem at once. |
| 4 | `domain/policy/PriceCalculator#orderTotal` | The total of the item lines; `financialSummary` is built by `domain/model/FinancialSummary#of`. |
| 5 | `domain/policy/ReturnWindowPolicy` | `returnStartDate = orderEndDate + 1`, `returnEndDate = orderEndDate + order.return.window-days` unless the client sent one. |
| 6 | `service/OrderService#applyClientFields` | `api/mapper/OrderMapper` maps the request DTOs to the domain model and assigns the item ids (`ITM-1`, `ITM-2`, ...). |
| 7 | `service/OrderIdGenerator#nextOrderId` | Produces `ORD-<epoch millis>-<random>`. |
| 8 | `repository/OrderRepository#save` | Spring Data writes the document; `config/MongoConfig` applies the conversions, the auditing fills `createdAt`/`updatedAt`/`createdBy`. |
| 9 | `service/OrderMetrics#orderCreated` | Increments the `orders.created` counter. |
| 10 | `service/IdempotencyService#complete` | Stores the response so that a retry replays it. On a failure `#release` frees the key. |
| 11 | `api/mapper/OrderMapper#toCreateResponse` | Builds the response body. |

**Errors**: `400 MALFORMED_REQUEST`, `422 VALIDATION_FAILED`, `422 RETURN_START_DATE_MISMATCH`,
`422 PAYMENT_AMOUNT_MISMATCH`, `409 IDEMPOTENCY_KEY_REUSED`, `409 IDEMPOTENCY_KEY_IN_PROGRESS`.

---

## 4. GET /api/v1/orders/{orderId}

**Request**: the path parameter only.

**Response** `200 OK` with `ETag: "<version>"`, the full order document.

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/OrderController#get` | Reads the path variable and calls the service. |
| 2 | `service/OrderService#get` | |
| 3 | `service/OrderService#requireOrder` | `repository/OrderRepository#findById`; an unknown id becomes `exception/OrderNotFoundException`. |
| 4 | `api/mapper/OrderMapper#toResponse` | Maps the document to `api/dto/response/OrderResponse`, including the exchanges. |
| 5 | `api/controller/OrderController#etag` | The version becomes the `ETag`. |

**Errors**: `404 ORDER_NOT_FOUND`.

---

## 5. GET /api/v1/orders

**Request**: `customerId`, `status`, `from`, `to`, `externalReference` and the pageable parameters
(`page`, `size`, `sort`).

**Response** `200 OK`, `api/dto/response/PageResponse`.

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/OrderController#search` | Binds the query parameters; `status` is converted to the `domain/model/OrderStatus` enum. |
| 2 | `service/OrderService#search` | |
| 3 | `repository/OrderRepositoryCustomImpl#search` | Builds the `Criteria` on `customerDetails.customerId`, `status`, `createdAt` and `externalReference`, counts with `MongoTemplate#count` and reads the page with `MongoTemplate#find`. The compound and the status indexes are used here. |
| 4 | `api/mapper/OrderMapper#toResponse` | Every element of the page is mapped. |
| 5 | `api/dto/response/PageResponse#from` | Wraps the Spring Data page. |

---

## 6. PUT /api/v1/orders/{orderId}

**Request** (`api/dto/request/ReplaceOrderRequest`): the same body as the create, plus `status` and
an optional `returnEndDate`. Header: `If-Match`.

**Response** `200 OK` with the new `ETag`.

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/OrderController#replace` | Binds the body, reads `If-Match`, calls the service. |
| 2 | `service/OrderService#replace` | Loads the order, then `domain/policy/OrderStatusTransitions#isImmutable` (a cancelled or closed order is `409 ORDER_IMMUTABLE`) and `#checkVersion` (`409 VERSION_CONFLICT`). |
| 3 | `service/OrderService#applyReplace` | Bean, cross field and exchange protection violations are collected together. |
| 4 | `service/OrderService#exchangeProtectionViolations` | An item that took part in an exchange may not disappear and may not shrink below its `exchangedQuantity` (`409 ORDER_HAS_EXCHANGES`). |
| 5 | `service/OrderService#applyClientFields` | The mapper copies the body; the server managed fields (`orderId`, `createdAt`, `createdBy`, `version`, `exchanges`, `returnsUsed`, `deliveredAt`, `exchangedQuantity`) are preserved. |
| 6 | `service/OrderService#applyReturnWindow` | The window is re-derived by `domain/policy/ReturnWindowPolicy`. |
| 7 | `service/OrderService#applyStatus` | `domain/policy/OrderStatusTransitions#isAllowed` decides (`409 INVALID_STATUS_TRANSITION`); `DELIVERED` sets `deliveredAt`. |
| 8 | `service/OrderService#save` | `repository/OrderRepository#save`; an `OptimisticLockingFailureException` becomes `409 VERSION_CONFLICT`. |
| 9 | `api/mapper/OrderMapper#toResponse` | Builds the answer and the new `ETag`. |

**Errors**: `404 ORDER_NOT_FOUND`, `409 INVALID_STATUS_TRANSITION`, `409 ORDER_IMMUTABLE`,
`409 ORDER_HAS_EXCHANGES`, `409 VERSION_CONFLICT`, `422 VALIDATION_FAILED`,
`422 PAYMENT_AMOUNT_MISMATCH`.

---

## 7. PATCH /api/v1/orders/{orderId}

**Request** (`application/merge-patch+json`): an RFC 7396 merge patch. Header: `If-Match`.

```json
{ "customerDetails": { "phone": "+919811111111" },
  "items": [ { "itemId": "ITM-1", "specifications": { "size": "L" } } ] }
```

**Response** `200 OK` with the patched order and the new `ETag`.

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/OrderController#patch` | Binds the patch as a `JsonNode`, reads `If-Match`. |
| 2 | `service/OrderPatchService#patch` | Loads the order through `service/OrderService#requireOrder`, then `guardImmutable` and `checkVersion`. |
| 3 | `service/OrderPatchService#mergeIntoRequest` | Projects the order onto the client writable fields with `api/mapper/OrderMapper#toReplaceRequest`, removes `returnStartDate` and `returnEndDate` so the server re-derives the window, and merges the patch into it. |
| 4 | `service/JsonMergePatchEngine#apply` | The RFC 7396 merge: `null` removes, an object merges, an array replaces. A patch that mentions a server owned field (`orderId`, `createdAt`, `createdBy`, `version`, `returnStartDate`, `returnsUsed`, `exchanges`, `financialSummary`, `totalAmount`) is rejected with `422 IMMUTABLE_FIELD`; an item field (`exchangedQuantity`, `source`) with `422 IMMUTABLE_FIELD` as well. |
| 5 | `service/JsonMergePatchEngine#mergeItemsInto` | The items are merged by `itemId`: an unknown id is `422 UNKNOWN_ITEM_ID`, a missing `itemId` is `422 ITEM_ID_REQUIRED`, a `null` items array is `422 ITEMS_NOT_REMOVABLE`, an item that is not an object is `422 INVALID_PATCH`. |
| 6 | `service/OrderPatchService#patch` | The merged projection is deserialised into a `ReplaceOrderRequest` and handed to `service/OrderService#applyReplace`, so a patch can never bypass a business rule. |
| 7 | `service/OrderService#applyReplace` → `#save` | The same path as the replace. |
| 8 | `api/mapper/OrderMapper#toResponse` | Builds the answer and the new `ETag`. |

**Errors**: `400 MALFORMED_REQUEST`, `404 ORDER_NOT_FOUND`, `409 ORDER_IMMUTABLE`,
`409 VERSION_CONFLICT`, `409 ORDER_HAS_EXCHANGES`, `422 IMMUTABLE_FIELD`, `422 UNKNOWN_ITEM_ID`,
`422 ITEMS_NOT_REMOVABLE`, `422 INVALID_PATCH`, `422 VALIDATION_FAILED`.

---

## 8. POST /api/v1/orders/{orderId}/exchanges?dryRun=true

**Request** (`api/dto/request/ExchangeRequest`)

```json
{ "originalItemId": "ITM-1", "quantity": 1, "reasonCode": "SIZE_MISMATCH", "reasonText": "Too tight",
  "newItem": { "productId": "P-101", "sku": "TSHIRT-BLK-L", "name": "Cotton T-Shirt (L)",
               "category": "APPAREL", "quantity": 1, "unitPrice": 4799.00, "discount": 0.00, "tax": 540.00 },
  "paymentDetails": { "method": "UPI", "amount": 500.00, "currency": "INR", "transactionRef": "TXN-88001" } }
```

**Response** `200 OK` with `status: "PREVIEW"`. Nothing is written.

```json
{ "exchangeId": "EXC-1765012845678-3310", "orderId": "ORD-1765012841234-4821", "status": "PREVIEW",
  "originalItemValue": 4999.00, "newItemValue": 5339.00, "priceDifference": 340.00, "amountPaid": 500.00,
  "balance": { "direction": "REFUND_TO_CUSTOMER", "amount": 160.00, "currency": "INR" },
  "returnsUsed": 0, "returnsRemaining": 1 }
```

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/ExchangeController#exchange` | Binds the body and `dryRun`, reads `Idempotency-Key`. |
| 2 | `service/ExchangeService#exchange` | The idempotency claim, the replay and the release, exactly as on a create. |
| 3 | `service/ExchangeService#doExchange` | Loads the order (`404 ORDER_NOT_FOUND`) and finds the original item. |
| 4 | `domain/policy/ExchangeEligibilityPolicy#evaluate` | The rules, each with its own code: `ORDER_NOT_DELIVERED`, `OUTSIDE_EXCHANGE_WINDOW`, `EXCHANGE_LIMIT_REACHED`, `ITEM_NOT_EXCHANGEABLE`, `QUANTITY_EXCEEDS_AVAILABLE`, `RE_EXCHANGE_NOT_ALLOWED`, `NEW_ITEM_NOT_SIMILAR` (the variant keys come from `order.exchange.variant-keys`). |
| 5 | `service/ExchangeService#paymentCheck` | The payment must carry a method, an amount, the right currency and a `transactionRef` or a `paymentToken`; the amount must cover the price difference, otherwise `422 EXCHANGE_PAYMENT_INSUFFICIENT` with `priceDifference` and `outstandingAmount`. |
| 6 | `domain/policy/PriceCalculator` | `perUnitNetPrice`, `lineValue` and `scale` produce `originalItemValue`, `newItemValue` and `priceDifference`; `domain/model/Balance` turns the difference into `NONE`, `PAYABLE_BY_CUSTOMER` or `REFUND_TO_CUSTOMER`. |
| 7 | `client/InventoryClient#isAvailable` | The stock check. The implementation is `client/InMemoryInventoryClient`, a **stub** that always reports the item as available. |
| 8 | `service/ExchangeService#buildExchange` | Builds the `domain/model/Exchange` with `service/OrderIdGenerator#nextExchangeId`. |
| 9 | `service/ExchangeService#itemsAfterExchange` | The original line gets its `exchangedQuantity` raised, the new item is appended with `source = EXCHANGE`. |
| 10 | `service/ExchangeService#summaryAfterExchange` | The `domain/model/FinancialSummary` is updated (paid, refund due, outstanding). |
| 11 | `service/ExchangeService#doExchange` (dry run) | The status is set to `PREVIEW` and the answer is returned. **No write.** |

**Errors**: `404 ORDER_NOT_FOUND`, the eligibility codes, `422 EXCHANGE_PAYMENT_INSUFFICIENT`,
`422 EXCHANGE_PAYMENT_INVALID`, `422 EXCHANGE_PAYMENT_CURRENCY_MISMATCH`,
`422 EXCHANGE_PAYMENT_REFERENCE_MISSING`, `422 INVENTORY_UNAVAILABLE`.

---

## 9. POST /api/v1/orders/{orderId}/exchanges

Same request as the preview. **Response** `201 Created`, `status: "CONFIRMED"`.

**Flow**: steps 1 to 10 of the preview, and then:

| # | Class | Step |
| --- | --- | --- |
| 11 | `repository/OrderRepositoryCustomImpl#applyExchange` | One `MongoTemplate#findAndModify` with the query `_id = orderId AND version = expectedVersion AND returnsUsed < maxReturns` and the update that sets `exchanges`, `items` and `financialSummary`, increments `returnsUsed` and `version`, and sets `updatedAt`. One document, one atomic operation, no transaction. |
| 12 | `service/ExchangeService#doExchange` | A `null` result means the guard did not match: `service/ExchangeService#concurrencyConflict` reads the order again and decides between `409 EXCHANGE_LIMIT_REACHED` and `409 VERSION_CONFLICT`. |
| 13 | `service/OrderMetrics#orderExchanged` | Increments the `orders.exchanged` counter. |
| 14 | `api/mapper/OrderMapper` | Builds the response (`ExchangeResponse`). |

Two concurrent exchanges cannot both pass: the version guard lets only one `findAndModify` match.

**Errors**: the codes of the preview, plus `409 EXCHANGE_LIMIT_REACHED`, `409 VERSION_CONFLICT`.

---

## 10. GET /api/v1/orders/{orderId}/exchanges

**Response** `200 OK`, a list of `api/dto/response/ExchangeSummary`.

**Flow**

| # | Class | Step |
| --- | --- | --- |
| 1 | `api/controller/ExchangeController#list` | Calls the service and maps the result. |
| 2 | `service/ExchangeService#exchangesOf` | Loads the order (`404 ORDER_NOT_FOUND`) and returns a copy of `domain/model/Exchange#exchanges`. |
| 3 | `api/mapper/OrderMapper#toExchangeSummary` | Maps every exchange to the summary. |

---

## 11. The error flow

Every exception that leaves a service is turned into a problem document by
`api/error/GlobalExceptionHandler` and nowhere else.

| Exception | Status | Code |
| --- | --- | --- |
| `exception/OrderNotFoundException` | 404 | `ORDER_NOT_FOUND` (+ `orderId`) |
| `exception/ConflictException` | 409 | the code the service passed (`VERSION_CONFLICT`, `ORDER_IMMUTABLE`, `INVALID_STATUS_TRANSITION`, `ORDER_HAS_EXCHANGES`, `EXCHANGE_LIMIT_REACHED`, `IDEMPOTENCY_KEY_REUSED`, `IDEMPOTENCY_KEY_IN_PROGRESS`) |
| `exception/BusinessValidationException` | 422 | `VALIDATION_FAILED` (+ `violations[]` and the details of the exchange) |
| `MethodArgumentNotValidException` | 422 | `VALIDATION_FAILED` (+ `violations[]` from the Bean Validation result) |
| `ConstraintViolationException` | 422 | `VALIDATION_FAILED` (+ `violations[]`) |
| `HttpMessageNotReadableException` | 400 | `MALFORMED_REQUEST` |
| `IllegalArgumentException`, a missing or wrong parameter | 400 | `BAD_REQUEST` |
| `HttpMediaTypeNotSupportedException` | 415 | `UNSUPPORTED_MEDIA_TYPE` |
| anything else | 500 | `INTERNAL_ERROR` |

The document always carries `type`, `title`, `status`, `detail`, `instance`, `code` and
`requestId` (the value from `service/RequestContext`). A stack trace or a MongoDB message never
reaches the client: the internal detail stays in the log, keyed by the request id.

---

## 12. The counters

`service/OrderMetrics` (Micrometer) publishes:

| Counter | Tags |
| --- | --- |
| `orders.created` | - |
| `orders.exchanged` | - |
| `orders.rejected` | `reason` = `VALIDATION`, `EXCHANGE`, `IDEMPOTENT_REPLAY`, `EXCHANGE_LIMIT_REACHED`, `VERSION_CONFLICT` |

They are scraped at `/actuator/prometheus`.

---

## 13. The persistence

| Collection | Content | Indexes |
| --- | --- | --- |
| `orders` | the order documents | `_id` (the order id), `{customerDetails.customerId: 1, createdAt: -1}`, `{status: 1, orderEndDate: 1}`, sparse unique `{externalReference: 1}` |
| `idempotency_keys` | the idempotency claims | `_id` (the key), TTL on `expiresAt` after 24 h |

The conversions of `config/MongoConfig` decide how the values are stored: `BigDecimal` as
`Decimal128`, `LocalDate` as `yyyy-MM-dd`, `Instant` as a date. The auditing fills `createdAt`,
`updatedAt` and `createdBy`.
