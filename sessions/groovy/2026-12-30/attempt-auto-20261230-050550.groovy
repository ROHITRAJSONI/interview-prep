// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.math.RoundingMode

class Txn {
    String tier
    String country
    BigDecimal amount
}

class Rule {
    String name
    Closure when
    Closure charge
}

class RuleBuilder {
    private final Rule built = new Rule()

    RuleBuilder(String name) { built.name = name }

    void when(Closure c)   { built.when = c }
    void charge(Closure c) { built.charge = c }

    Rule build() {
        if (built.when == null || built.charge == null) {
            throw new IllegalStateException("Rule '${built.name}' needs both when{} and charge{}")
        }
        built
    }
}

class RuleSet {
    private final List<Rule> rules = []

    static RuleSet build(@DelegatesTo(RuleSet) Closure body) {
        RuleSet rs = new RuleSet()
        Closure c = (Closure) body.clone()
        c.resolveStrategy = Closure.DELEGATE_FIRST
        c.delegate = rs
        c.call()
        rs
    }

    void rule(String name, @DelegatesTo(RuleBuilder) Closure body) {
        RuleBuilder b = new RuleBuilder(name)
        Closure c = (Closure) body.clone()
        c.resolveStrategy = Closure.DELEGATE_FIRST
        c.delegate = b
        c.call()
        rules << b.build()
    }

    // First matching rule wins (order matters). Returns fee rounded to 2 dp.
    BigDecimal feeFor(Txn t) {
        for (Rule r : rules) {
            if (evaluate(r.when, t) as boolean) {
                BigDecimal fee = evaluate(r.charge, t) as BigDecimal
                return fee.setScale(2, RoundingMode.HALF_EVEN)
            }
        }
        throw new IllegalStateException('No rule matched; add a catch-all rule')
    }

    private static Object evaluate(Closure c, Txn t) {
        Closure copy = (Closure) c.clone()      // never mutate the shared closure (thread safety)
        copy.resolveStrategy = Closure.DELEGATE_FIRST
        copy.delegate = t
        copy.call()
    }
}

RuleSet rules = RuleSet.build {
    rule('waive-premium') {
        when   { tier == 'PREMIUM' }
        charge { 0 }
    }
    rule('large-international') {
        when   { country != 'US' && amount > 10000 }
        charge { amount * 0.015 }
    }
    rule('international') {
        when   { country != 'US' }
        charge { 25 }
    }
    rule('default') {
        when   { true }
        charge { amount * 0.001 }
    }
}

assert rules.feeFor(new Txn(tier: 'PREMIUM',  country: 'DE', amount: 500))   == 0.00
assert rules.feeFor(new Txn(tier: 'STANDARD', country: 'DE', amount: 20000)) == 300.00
assert rules.feeFor(new Txn(tier: 'STANDARD', country: 'DE', amount: 100))   == 25.00
assert rules.feeFor(new Txn(tier: 'STANDARD', country: 'US', amount: 2000))  == 2.00
println 'all rule checks passed'
