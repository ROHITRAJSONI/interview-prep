// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.*;
import java.util.function.Supplier;

public class Solution {

    interface Provider<T> { T get(); }

    interface Scope {
        <T> T get(Object key, Supplier<T> creator);
    }

    /** One instance per container. */
    static final class SingletonScope implements Scope {
        private final Map<Object, Object> cache = new HashMap<>();
        @SuppressWarnings("unchecked")
        public synchronized <T> T get(Object key, Supplier<T> c) {
            return (T) cache.computeIfAbsent(key, k -> c.get());
        }
    }

    /** One instance per thread, like a request scope in a thread-per-request server. */
    static final class RequestScope implements Scope {
        private final ThreadLocal<Map<Object, Object>> store = ThreadLocal.withInitial(HashMap::new);
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Supplier<T> c) {
            return (T) store.get().computeIfAbsent(key, k -> c.get());
        }
        void clear() { store.remove(); }
    }

    static final Scope PROTOTYPE = new Scope() {
        public <T> T get(Object key, Supplier<T> c) { return c.get(); }
    };

    static final class Container {
        private final Map<Class<?>, Supplier<?>> bindings = new HashMap<>();

        <T> void bind(Class<T> type, Scope scope, java.util.function.Function<Container, T> factory) {
            bindings.put(type, () -> scope.get(type, () -> factory.apply(this)));
        }

        @SuppressWarnings("unchecked")
        <T> T get(Class<T> type) {
            Supplier<?> s = bindings.get(type);
            if (s == null) throw new IllegalStateException("No binding for " + type.getName());
            return (T) s.get();
        }

        /** Lazy handle: resolves through the scope on every get(), so a long-lived
         *  singleton can hold a request-scoped dependency safely. */
        <T> Provider<T> provider(Class<T> type) { return () -> get(type); }
    }

    // ---- demo domain ----
    static final class RequestContext {
        private static int counter = 0;
        final int id = ++counter;
    }

    static final class AuditService {            // singleton
        private final Provider<RequestContext> ctx;
        AuditService(Provider<RequestContext> ctx) { this.ctx = ctx; }
        String record(String action) { return "req#" + ctx.get().id + " " + action; }
    }

    public static void main(String[] args) throws Exception {
        Container c = new Container();
        RequestScope request = new RequestScope();
        c.bind(RequestContext.class, request, k -> new RequestContext());
        c.bind(AuditService.class, new SingletonScope(), k -> new AuditService(k.provider(RequestContext.class)));

        AuditService audit = c.get(AuditService.class);
        System.out.println(audit.record("login"));      // req#1 login
        System.out.println(audit.record("transfer"));   // req#1 transfer (same thread/request)
        System.out.println(audit == c.get(AuditService.class)); // true

        String[] other = new String[1];
        Thread t = new Thread(() -> other[0] = audit.record("login"));
        t.start(); t.join();
        System.out.println(other[0]);                   // req#2 login
        request.clear();
        System.out.println(audit.record("after-clear")); // req#3 after-clear
    }
}
