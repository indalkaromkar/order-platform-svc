// =============================================================================
// Index migration for prod, where spring.data.mongodb.auto-index-creation is off.
//
//   mongosh "mongodb://<user>:<password>@<host>:27017/<database>?authSource=admin" mongo/create-indexes.js
//
// The script is idempotent: every createIndex call is safe to run again.
// =============================================================================

const dbName = process.env.MONGO_DB_NAME || "orderdb";
const database = db.getSiblingDB(dbName);

database.orders.createIndex(
    { "customerDetails.customerId": 1, createdAt: -1 },
    { name: "customer_created_at_idx" }
);

// The unique index on _id is created by MongoDB itself and cannot be redefined.
database.orders.createIndex(
    { status: 1, orderEndDate: 1 },
    { name: "status_order_end_date_idx" }
);

// Sparse and unique: orders without an external reference do not collide.
database.orders.createIndex(
    { externalReference: 1 },
    {
        name: "external_reference_idx",
        unique: true,
        partialFilterExpression: { externalReference: { $type: "string" } }
    }
);

database.idempotency_keys.createIndex(
    { expiresAt: 1 },
    { name: "idempotency_expiry_idx", expireAfterSeconds: 0 }
);

print("Indexes created on " + dbName);
