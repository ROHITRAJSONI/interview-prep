// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import com.mongodb.MongoException;
import com.mongodb.ReadConcern;
import com.mongodb.TransactionOptions;
import com.mongodb.WriteConcern;
import com.mongodb.client.ClientSession;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Updates;
import org.bson.Document;

import java.util.Date;

/** Idempotent, atomic money transfer on MongoDB (replica set required for transactions). */
public class Solution {

    public enum Result { APPLIED, DUPLICATE, INSUFFICIENT_FUNDS, ACCOUNT_NOT_FOUND }

    private static class Rejected extends RuntimeException {
        final Result result;
        Rejected(Result r) { super(r.name(), null, false, false); this.result = r; }
    }

    private final MongoClient client;
    private final MongoCollection<Document> accounts;
    private final MongoCollection<Document> transfers;

    public Solution(MongoClient client, String dbName) {
        this.client = client;
        var db = client.getDatabase(dbName);
        this.accounts = db.getCollection("accounts");
        this.transfers = db.getCollection("transfers");
        // The unique index is what makes idempotency race-safe.
        transfers.createIndex(Indexes.ascending("idempotencyKey"), new IndexOptions().unique(true));
    }

    /** amountMinor is in minor units (cents) as a long - never double for money. */
    public Result transfer(String idempotencyKey, String from, String to, long amountMinor) {
        if (amountMinor <= 0 || from.equals(to)) throw new IllegalArgumentException("bad transfer");

        TransactionOptions opts = TransactionOptions.builder()
                .readConcern(ReadConcern.SNAPSHOT)
                .writeConcern(WriteConcern.MAJORITY)
                .build();

        try (ClientSession session = client.startSession()) {
            // withTransaction retries TransientTransactionError and UnknownTransactionCommitResult.
            return session.withTransaction(() -> {
                // 1. Claim the idempotency key. A duplicate aborts the txn with E11000.
                transfers.insertOne(session, new Document("idempotencyKey", idempotencyKey)
                        .append("from", from).append("to", to)
                        .append("amount", amountMinor).append("at", new Date()));

                // 2. Conditional debit: the guard and the update are one atomic operation.
                var debit = accounts.updateOne(session,
                        Filters.and(Filters.eq("_id", from), Filters.gte("balance", amountMinor)),
                        Updates.inc("balance", -amountMinor));
                if (debit.getModifiedCount() == 0) {
                    boolean exists = accounts.countDocuments(session, Filters.eq("_id", from)) > 0;
                    throw new Rejected(exists ? Result.INSUFFICIENT_FUNDS : Result.ACCOUNT_NOT_FOUND);
                }

                // 3. Credit.
                var credit = accounts.updateOne(session, Filters.eq("_id", to), Updates.inc("balance", amountMinor));
                if (credit.getMatchedCount() == 0) throw new Rejected(Result.ACCOUNT_NOT_FOUND);
                return Result.APPLIED;
            }, opts);
        } catch (Rejected r) {
            return r.result; // transaction aborted -> insert of the key rolled back too
        } catch (MongoException e) {
            if (e.getCode() == 11000 || (e.getMessage() != null && e.getMessage().contains("E11000"))) {
                return Result.DUPLICATE;
            }
            throw e;
        }
    }

    public static void main(String[] args) {
        String uri = args.length > 0 ? args[0] : "mongodb://localhost:27017/?replicaSet=rs0";
        try (MongoClient client = MongoClients.create(uri)) {
            Solution s = new Solution(client, "bank_demo");
            s.accounts.drop(); s.transfers.drop();
            s.accounts.insertOne(new Document("_id", "A").append("balance", 10_000L));
            s.accounts.insertOne(new Document("_id", "B").append("balance", 0L));
            System.out.println(s.transfer("k1", "A", "B", 6_000)); // APPLIED
            System.out.println(s.transfer("k1", "A", "B", 6_000)); // DUPLICATE
            System.out.println(s.transfer("k2", "A", "B", 6_000)); // INSUFFICIENT_FUNDS
        }
    }
}
