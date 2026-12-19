// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.function.LongSupplier;

/** Circuit breaker built with the State pattern. */
public class Solution {

    static class CircuitOpenException extends RuntimeException {
        CircuitOpenException() { super("circuit is open"); }
    }

    /** State interface: each state decides whether a call may proceed and reacts to the outcome. */
    private interface State {
        boolean allowCall(CircuitBreaker cb);
        void onSuccess(CircuitBreaker cb);
        void onFailure(CircuitBreaker cb);
    }

    static class CircuitBreaker {
        private final int failureThreshold;
        private final int halfOpenSuccesses;
        private final long openNanos;
        private final LongSupplier clock; // injectable for tests

        private State state = new Closed();
        private int failures;
        private int trialSuccesses;
        private boolean trialInFlight;
        private long openedAt;

        CircuitBreaker(int failureThreshold, int halfOpenSuccesses, Duration openDuration, LongSupplier nanoClock) {
            this.failureThreshold = failureThreshold;
            this.halfOpenSuccesses = halfOpenSuccesses;
            this.openNanos = openDuration.toNanos();
            this.clock = nanoClock;
        }

        String stateName() { synchronized (this) { return state.getClass().getSimpleName().toUpperCase(); } }

        <T> T call(Callable<T> action) throws Exception {
            synchronized (this) {
                if (!state.allowCall(this)) throw new CircuitOpenException();
            }
            T result;
            try {
                result = action.call();   // remote call is made OUTSIDE the lock
            } catch (Exception e) {
                synchronized (this) { state.onFailure(this); }
                throw e;
            }
            synchronized (this) { state.onSuccess(this); }
            return result;
        }

        private void transitionTo(State next) { state = next; }

        private final class Closed implements State {
            public boolean allowCall(CircuitBreaker cb) { return true; }
            public void onSuccess(CircuitBreaker cb) { failures = 0; }   // consecutive failures only
            public void onFailure(CircuitBreaker cb) {
                if (++failures >= failureThreshold) {
                    openedAt = clock.getAsLong();
                    transitionTo(new Open());
                }
            }
        }

        private final class Open implements State {
            public boolean allowCall(CircuitBreaker cb) {
                if (clock.getAsLong() - openedAt >= openNanos) {
                    trialSuccesses = 0;
                    trialInFlight = true;          // this caller is the first trial
                    transitionTo(new HalfOpen());
                    return true;
                }
                return false;                      // fail fast
            }
            public void onSuccess(CircuitBreaker cb) { /* late result from before opening: ignore */ }
            public void onFailure(CircuitBreaker cb) { /* ignore */ }
        }

        private final class HalfOpen implements State {
            public boolean allowCall(CircuitBreaker cb) {
                if (trialInFlight) return false;   // only one probe at a time
                trialInFlight = true;
                return true;
            }
            public void onSuccess(CircuitBreaker cb) {
                trialInFlight = false;
                if (++trialSuccesses >= halfOpenSuccesses) {
                    failures = 0;
                    transitionTo(new Closed());
                }
            }
            public void onFailure(CircuitBreaker cb) {
                trialInFlight = false;
                openedAt = clock.getAsLong();
                transitionTo(new Open());          // any failed probe re-opens
            }
        }
    }

    public static void main(String[] args) throws Exception {
        long[] now = {0};
        CircuitBreaker cb = new CircuitBreaker(3, 2, Duration.ofSeconds(10), () -> now[0]);
        Callable<String> bad = () -> { throw new java.io.IOException("gateway down"); };
        Callable<String> good = () -> "OK";

        for (int i = 0; i < 3; i++) {
            try { cb.call(bad); } catch (java.io.IOException e) { /* expected */ }
        }
        System.out.println("after 3 failures: " + cb.stateName());           // OPEN
        try { cb.call(good); } catch (CircuitOpenException e) { System.out.println("fast-fail: " + e.getMessage()); }

        now[0] += Duration.ofSeconds(10).toNanos();
        System.out.println("probe 1: " + cb.call(good) + " -> " + cb.stateName()); // HALFOPEN
        System.out.println("probe 2: " + cb.call(good) + " -> " + cb.stateName()); // CLOSED

        for (int i = 0; i < 3; i++) { try { cb.call(bad); } catch (java.io.IOException e) { } }
        now[0] += Duration.ofSeconds(10).toNanos();
        try { cb.call(bad); } catch (java.io.IOException e) { }
        System.out.println("failed probe: " + cb.stateName());               // OPEN
    }
}
