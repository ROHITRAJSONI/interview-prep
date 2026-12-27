// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.stream.*;

/**
 * Keyset (cursor) pagination over a transactions collection, newest first.
 * The in-memory store mimics:
 *   find({accountId, $or:[{ts:{$lt:T}}, {ts:T, _id:{$lt:ID}}]})
 *     .sort({ts:-1, _id:-1}).limit(n+1)
 * backed by index {accountId:1, ts:-1, _id:-1}.
 */
public class Solution {

    record Txn(String id, String accountId, long ts, long amountCents) {}

    record Page(List<Txn> items, String nextCursor) {}

    static class TxnCollection {
        // Sorted like the compound index: accountId asc, ts desc, _id desc
        private final TreeSet<Txn> index = new TreeSet<>(
            Comparator.comparing(Txn::accountId)
                .thenComparing(Comparator.comparingLong(Txn::ts).reversed())
                .thenComparing(Comparator.comparing(Txn::id).reversed()));

        void insert(Txn t) {
            if (!index.add(t)) throw new IllegalStateException("duplicate key");
        }

        Page page(String accountId, String cursor, int limit) {
            if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit 1..100");
            Stream<Txn> s = index.stream().filter(t -> t.accountId().equals(accountId));
            if (cursor != null) {
                String[] p = decode(cursor);
                long ts = Long.parseLong(p[0]);
                String id = p[1];
                // $or:[{ts:{$lt:ts}},{ts:ts,_id:{$lt:id}}]
                s = s.filter(t -> t.ts() < ts || (t.ts() == ts && t.id().compareTo(id) < 0));
            }
            List<Txn> rows = s.limit(limit + 1L).collect(Collectors.toList()); // fetch one extra
            boolean more = rows.size() > limit;
            List<Txn> items = more ? rows.subList(0, limit) : rows;
            String next = more ? encode(items.get(items.size() - 1)) : null;
            return new Page(List.copyOf(items), next);
        }
    }

    static String encode(Txn t) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString((t.ts() + "|" + t.id()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static String[] decode(String c) {
        String raw = new String(Base64.getUrlDecoder().decode(c), java.nio.charset.StandardCharsets.UTF_8);
        String[] p = raw.split("\\|", 2);
        if (p.length != 2) throw new IllegalArgumentException("bad cursor");
        return p;
    }

    public static void main(String[] args) {
        TxnCollection c = new TxnCollection();
        // Several txns share the same timestamp: offset/ts-only paging would skip or repeat them.
        c.insert(new Txn("t1", "A", 100, 10));
        c.insert(new Txn("t2", "A", 200, 20));
        c.insert(new Txn("t3", "A", 200, 30));
        c.insert(new Txn("t4", "A", 200, 40));
        c.insert(new Txn("t5", "A", 300, 50));
        c.insert(new Txn("x1", "B", 999, 99));

        List<String> seen = new ArrayList<>();
        String cursor = null;
        do {
            Page p = c.page("A", cursor, 2);
            System.out.println(p.items().stream().map(Txn::id).toList() + " next=" + (p.nextCursor() != null));
            p.items().forEach(t -> seen.add(t.id()));
            cursor = p.nextCursor();
        } while (cursor != null);

        System.out.println(seen);
        if (!seen.equals(List.of("t5", "t4", "t3", "t2", "t1"))) throw new AssertionError(seen);
        System.out.println("OK");
    }
}
