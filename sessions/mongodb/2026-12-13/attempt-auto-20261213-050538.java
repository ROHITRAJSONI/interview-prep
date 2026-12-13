// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Optimistic concurrency on a MongoDB-style document using a version field.
 * The in-memory collection mimics updateOne({_id, version}, {$set..., $inc:{version:1}}).
 */
public class Solution {

    record Account(String id, long balanceCents, long version) {}

    /** Minimal stand-in for the driver: atomic compare-and-set on version. */
    static class AccountCollection {
        private final ConcurrentHashMap<String, Account> store = new ConcurrentHashMap<>();

        void insert(Account a) {
            if (store.putIfAbsent(a.id(), a) != null) throw new IllegalStateException("duplicate key");
        }

        Optional<Account> find(String id) { return Optional.ofNullable(store.get(id)); }

        /** Equivalent of updateOne(and(eq(_id), eq(version, expected)), set(balance), inc(version)) -> matchedCount==1 */
        boolean replaceIfVersion(String id, long expectedVersion, long newBalance) {
            boolean[] ok = {false};
            store.computeIfPresent(id, (k, cur) -> {
                if (cur.version() != expectedVersion) return cur;
                ok[0] = true;
                return new Account(k, newBalance, cur.version() + 1);
            });
            return ok[0];
        }
    }

    static class InsufficientFundsException extends RuntimeException {
        InsufficientFundsException(String m) { super(m); }
    }

    static class ConflictException extends RuntimeException {
        ConflictException(String m) { super(m); }
    }

    static class AccountService {
        private static final int MAX_RETRIES = 10;
        private final AccountCollection accounts;
        final AtomicInteger retries = new AtomicInteger();

        AccountService(AccountCollection accounts) { this.accounts = accounts; }

        long withdraw(String id, long amountCents) {
            if (amountCents <= 0) throw new IllegalArgumentException("amount must be positive");
            for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
                Account cur = accounts.find(id).orElseThrow(() -> new NoSuchElementException(id));
                if (cur.balanceCents() < amountCents) {
                    throw new InsufficientFundsException("balance " + cur.balanceCents());
                }
                long next = cur.balanceCents() - amountCents;
                if (accounts.replaceIfVersion(id, cur.version(), next)) return next;
                retries.incrementAndGet();
                // jittered backoff to avoid retry storms
                try { Thread.sleep(ThreadLocalRandom.current().nextInt(1, 4)); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new ConflictException("interrupted"); }
            }
            throw new ConflictException("too much contention on " + id);
        }
    }

    public static void main(String[] args) throws Exception {
        AccountCollection col = new AccountCollection();
        col.insert(new Account("A1", 10_000, 0));
        AccountService svc = new AccountService(col);

        int threads = 20, perThread = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            fs.add(pool.submit(() -> {
                int failed = 0;
                for (int i = 0; i < perThread; i++) {
                    try { svc.withdraw("A1", 100); }
                    catch (ConflictException e) { failed++; }
                }
                return failed;
            }));
        }
        int conflicts = 0;
        for (Future<Integer> f : fs) conflicts += f.get();
        pool.shutdown();

        Account end = col.find("A1").orElseThrow();
        long withdrawn = (long) (threads * perThread - conflicts) * 100;
        System.out.println("balance=" + end.balanceCents() + " version=" + end.version());
        if (end.balanceCents() != 10_000 - withdrawn || end.version() != threads * perThread - conflicts)
            throw new AssertionError("lost update!");
        try { svc.withdraw("A1", 1_000_000); }
        catch (InsufficientFundsException e) { System.out.println("rejected: " + e.getMessage()); }
        System.out.println("OK, no lost updates");
    }
}
