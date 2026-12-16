// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import groovy.transform.CompileStatic
import groovy.transform.Immutable

@Immutable
class Txn {
    String id
    String account
    BigDecimal amount   // positive = credit, negative = debit
    String type         // e.g. TRANSFER, FEE
}

@CompileStatic
class TxnReport {

    /** Parses "id,account,amount,type" lines; skips blank lines and the header, collects bad lines. */
    static Map<String, Object> parse(List<String> lines) {
        List<Txn> good = []
        List<String> bad = []
        lines.eachWithIndex { String raw, int i ->
            String line = raw?.trim()
            if (!line || line.startsWith('id,')) return
            List<String> p = line.split(',', -1).collect { it.trim() }
            try {
                if (p.size() != 4 || p.any { !it }) throw new IllegalArgumentException('bad column count')
                good << new Txn(p[0], p[1], new BigDecimal(p[2]), p[3])
            } catch (IllegalArgumentException e) {   // NumberFormatException extends this
                bad << ("line ${i + 1}: ${e.message}: ${line}" as String)
            }
        }
        [good: good, bad: bad] as Map<String, Object>
    }

    /** Drops repeated ids, keeping the first occurrence. */
    static List<Txn> dedupe(List<Txn> txns) {
        Set<String> seen = [] as Set
        txns.findAll { Txn t -> seen.add(t.id) }
    }

    /** Per-account summary, sorted by net balance descending then account name. */
    static List<Map<String, Object>> summarize(List<Txn> txns) {
        Map<String, List<Txn>> byAcct = txns.groupBy { Txn t -> t.account }
        List<Map<String, Object>> rows = byAcct.collect { String acct, List<Txn> ts ->
            BigDecimal credits = ts.findAll { it.amount > 0 }.sum { Txn t -> t.amount } as BigDecimal ?: 0.0G
            BigDecimal debits = ts.findAll { it.amount < 0 }.sum { Txn t -> t.amount } as BigDecimal ?: 0.0G
            Map<String, Object> row = [account: acct, count: ts.size(), credits: credits,
                                       debits: debits, net: credits + debits] as Map<String, Object>
            row
        }
        rows.sort { a, b -> (b.net as BigDecimal) <=> (a.net as BigDecimal) ?: (a.account as String) <=> (b.account as String) }
    }

    static void main(String[] args) {
        List<String> input = [
            'id,account,amount,type',
            't1,ACC-1,100.50,TRANSFER',
            't2,ACC-2,-20.00,FEE',
            't1,ACC-1,100.50,TRANSFER',   // duplicate id
            't3,ACC-1,-30.25,FEE',
            '',
            't4,ACC-3,abc,TRANSFER',      // bad amount
            't5,ACC-2,500,TRANSFER',
            't6,ACC-3'                    // bad column count
        ]
        Map<String, Object> parsed = parse(input)
        List<Txn> clean = dedupe(parsed.good as List<Txn>)
        summarize(clean).each { Map<String, Object> r ->
            println "${r.account} count=${r.count} credits=${r.credits} debits=${r.debits} net=${r.net}"
        }
        (parsed.bad as List<String>).each { println "REJECTED ${it}" }
    }
}
