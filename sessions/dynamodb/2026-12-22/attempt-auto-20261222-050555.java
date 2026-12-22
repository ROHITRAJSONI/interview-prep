// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Paginated transaction history over a single-table layout, with a tamper-proof opaque cursor.
 * The "table" is an in-memory sorted map that mimics DynamoDB Query semantics
 * (partition key equality + sort key condition, ScanIndexForward, Limit, ExclusiveStartKey).
 */
public class Solution {

    record Key(String pk, String sk) implements Comparable<Key> {
        public int compareTo(Key o) {
            int c = pk.compareTo(o.pk);
            return c != 0 ? c : sk.compareTo(o.sk);
        }
    }

    record Item(Key key, String type, long amountCents) {}

    record Page(List<Item> items, String nextToken) {}

    /** Minimal fake of a DynamoDB table. */
    static class FakeTable {
        private final NavigableMap<Key, Item> data = new TreeMap<>();
        void put(Item i) { data.put(i.key(), i); }

        /** Query PK = pk AND begins_with(SK, prefix); Limit applies BEFORE filters (like DynamoDB). */
        List<Item> query(String pk, String skPrefix, boolean forward, int limit, Key exclusiveStart) {
            NavigableMap<Key, Item> view = forward ? data : data.descendingMap();
            List<Item> out = new ArrayList<>();
            for (Item i : view.values()) {
                if (!i.key().pk().equals(pk) || !i.key().sk().startsWith(skPrefix)) continue;
                if (exclusiveStart != null) {
                    int c = i.key().compareTo(exclusiveStart);
                    if (forward ? c <= 0 : c >= 0) continue;
                }
                out.add(i);
                if (out.size() == limit) break;
            }
            return out;
        }
    }

    /** Encodes LastEvaluatedKey as base64(pk|sk).hmac and binds it to the caller's account. */
    static class CursorCodec {
        private final byte[] secret;
        CursorCodec(byte[] secret) { this.secret = secret; }

        String encode(Key k) {
            String payload = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((k.pk() + "\n" + k.sk()).getBytes(StandardCharsets.UTF_8));
            return payload + "." + sign(payload);
        }

        Key decode(String token, String expectedPk) {
            String[] parts = token.split("\\.");
            if (parts.length != 2 || !constantTimeEquals(sign(parts[0]), parts[1]))
                throw new IllegalArgumentException("invalid cursor");
            String[] kv = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8).split("\n", 2);
            if (kv.length != 2 || !kv[0].equals(expectedPk))      // cursor from another account => reject
                throw new IllegalArgumentException("cursor does not belong to this account");
            return new Key(kv[0], kv[1]);
        }

        private String sign(String payload) {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(secret, "HmacSHA256"));
                return Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            } catch (Exception e) { throw new IllegalStateException(e); }
        }

        private static boolean constantTimeEquals(String a, String b) {
            return java.security.MessageDigest.isEqual(
                    a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
        }
    }

    static class HistoryService {
        private final FakeTable table;
        private final CursorCodec codec;
        HistoryService(FakeTable t, CursorCodec c) { table = t; codec = c; }

        /** Newest first. Fetches limit+1 so "has more" is exact and no empty last page appears. */
        Page history(String accountId, String month, int limit, String token) {
            if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit 1..100");
            String pk = "ACCT#" + accountId;
            Key start = token == null ? null : codec.decode(token, pk);
            List<Item> rows = table.query(pk, "TXN#" + (month == null ? "" : month), false, limit + 1, start);
            boolean more = rows.size() > limit;
            List<Item> page = more ? rows.subList(0, limit) : rows;
            String next = more ? codec.encode(page.get(page.size() - 1).key()) : null;
            return new Page(List.copyOf(page), next);
        }
    }

    public static void main(String[] args) {
        FakeTable t = new FakeTable();
        for (int d = 1; d <= 7; d++)   // SK = TXN#<ISO date>#<txnId> sorts chronologically
            t.put(new Item(new Key("ACCT#A1", String.format("TXN#2026-12-%02d#t%d", d, d)), "DEBIT", d * 100L));
        t.put(new Item(new Key("ACCT#A1", "TXN#2026-11-30#t0"), "CREDIT", 5000));
        t.put(new Item(new Key("ACCT#A1", "BALANCE"), "BALANCE", 12345));      // different entity, same PK
        t.put(new Item(new Key("ACCT#B2", "TXN#2026-12-01#x1"), "DEBIT", 1));   // another customer

        HistoryService svc = new HistoryService(t, new CursorCodec("s3cret".getBytes(StandardCharsets.UTF_8)));

        String token = null;
        int pageNo = 1;
        do {
            Page p = svc.history("A1", "2026-12", 3, token);
            System.out.println("page " + pageNo++ + ": " + p.items().stream().map(i -> i.key().sk()).toList());
            token = p.nextToken();
        } while (token != null);

        Page first = svc.history("A1", null, 2, null);
        System.out.println("all months: " + first.items().stream().map(i -> i.key().sk()).toList());
        try { svc.history("B2", null, 2, first.nextToken()); }
        catch (IllegalArgumentException e) { System.out.println("rejected: " + e.getMessage()); }
        try { svc.history("A1", null, 2, first.nextToken() + "x"); }
        catch (IllegalArgumentException e) { System.out.println("rejected: " + e.getMessage()); }
    }
}
