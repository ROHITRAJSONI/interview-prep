// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.lang.annotation.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Supplier;

/** Mini DI container: named bindings, set/map multibindings, and proxy-based interceptors. */
public class Solution {

    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.PARAMETER)
    @interface Named { String value(); }

    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD)
    @interface Audited {}

    /** Key = type + optional name (like Guice Key / Spring @Qualifier). */
    record Key<T>(Class<T> type, String name) {
        static <T> Key<T> of(Class<T> t) { return new Key<>(t, ""); }
        static <T> Key<T> of(Class<T> t, String n) { return new Key<>(t, n); }
    }

    interface Interceptor { Object invoke(Method m, Object[] args, Supplier<Object> proceed) throws Throwable; }

    static class Injector {
        private final Map<Key<?>, Supplier<?>> bindings = new HashMap<>();
        private final Map<Class<?>, Map<String, Supplier<?>>> multi = new HashMap<>();
        private final Map<Key<?>, Object> singletons = new HashMap<>();
        private final Deque<Key<?>> resolving = new ArrayDeque<>();
        private final List<Interceptor> interceptors = new ArrayList<>();

        <T> Injector bind(Key<T> k, Supplier<? extends T> s) { bindings.put(k, s); return this; }
        <T> Injector bindInstance(Class<T> t, String name, T v) { return bind(Key.of(t, name), () -> v); }
        <T> Injector bindMulti(Class<T> t, String id, Supplier<? extends T> s) {
            multi.computeIfAbsent(t, x -> new LinkedHashMap<>()).put(id, s); return this;
        }
        Injector intercept(Interceptor i) { interceptors.add(i); return this; }

        @SuppressWarnings("unchecked")
        <T> T get(Key<T> key) {
            if (resolving.contains(key)) throw new IllegalStateException("Cycle: " + resolving + " -> " + key);
            Object cached = singletons.get(key);
            if (cached != null) return (T) cached;
            resolving.push(key);
            try {
                Supplier<?> s = bindings.get(key);
                T instance = s != null ? (T) s.get() : construct(key.type());
                instance = maybeProxy(key.type(), instance);
                singletons.put(key, instance);
                return instance;
            } finally { resolving.pop(); }
        }
        <T> T get(Class<T> t) { return get(Key.of(t)); }

        /** All multibound implementations, in registration order. */
        @SuppressWarnings("unchecked")
        <T> Map<String, T> getMap(Class<T> t) {
            Map<String, T> out = new LinkedHashMap<>();
            multi.getOrDefault(t, Map.of()).forEach((id, s) -> out.put(id, (T) s.get()));
            return Collections.unmodifiableMap(out);
        }
        <T> Set<T> getSet(Class<T> t) { return new LinkedHashSet<>(getMap(t).values()); }

        private <T> T construct(Class<T> type) {
            if (type.isInterface() || Modifier.isAbstract(type.getModifiers()))
                throw new IllegalStateException("No binding for " + type.getName());
            Constructor<?>[] cs = type.getDeclaredConstructors();
            Constructor<?> c = Arrays.stream(cs).max(Comparator.comparingInt(Constructor::getParameterCount)).orElseThrow();
            Parameter[] ps = c.getParameters();
            Object[] args = new Object[ps.length];
            for (int i = 0; i < ps.length; i++) {
                Named n = ps[i].getAnnotation(Named.class);
                args[i] = resolveParam(ps[i], n == null ? "" : n.value());
            }
            try { c.setAccessible(true); return type.cast(c.newInstance(args)); }
            catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        }

        private Object resolveParam(Parameter p, String name) {
            Class<?> raw = p.getType();
            if (raw == Set.class || raw == Map.class) {
                ParameterizedType pt = (ParameterizedType) p.getParameterizedType();
                Type[] ta = pt.getActualTypeArguments();
                Class<?> elem = (Class<?>) ta[ta.length - 1];
                return raw == Set.class ? getSet(elem) : getMap(elem);
            }
            return get(Key.of(raw, name));
        }

        @SuppressWarnings("unchecked")
        private <T> T maybeProxy(Class<T> type, T instance) {
            if (interceptors.isEmpty() || !type.isInterface()) return instance;
            return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, m, args) -> {
                Method impl = instance.getClass().getMethod(m.getName(), m.getParameterTypes());
                if (!impl.isAnnotationPresent(Audited.class)) return invoke(impl, instance, args);
                return chain(0, impl, instance, args);
            });
        }
        private Object chain(int i, Method m, Object target, Object[] args) throws Throwable {
            if (i == interceptors.size()) return invoke(m, target, args);
            return interceptors.get(i).invoke(m, args, () -> {
                try { return chain(i + 1, m, target, args); }
                catch (Throwable t) { throw new RuntimeException(t); }
            });
        }
        private static Object invoke(Method m, Object t, Object[] a) throws Throwable {
            try { return m.invoke(t, a); } catch (InvocationTargetException e) { throw e.getCause(); }
        }
    }

    // ---- Demo domain ----
    interface PaymentProcessor { String type(); @Audited String pay(long cents); }
    static class CardProcessor implements PaymentProcessor {
        public String type() { return "CARD"; }
        @Audited public String pay(long c) { return "card:" + c; }
    }
    static class AchProcessor implements PaymentProcessor {
        public String type() { return "ACH"; }
        @Audited public String pay(long c) { return "ach:" + c; }
    }
    interface Clock { long now(); }

    static class PaymentRouter {
        private final Map<String, PaymentProcessor> byType;
        private final String region;
        PaymentRouter(Map<String, PaymentProcessor> byType, @Named("region") String region) {
            this.byType = byType; this.region = region;
        }
        String route(String type, long cents) {
            PaymentProcessor p = byType.get(type);
            if (p == null) throw new IllegalArgumentException("Unsupported: " + type);
            return region + "/" + p.pay(cents);
        }
    }

    public static void main(String[] args) {
        List<String> audit = new ArrayList<>();
        Injector inj = new Injector()
            .bindInstance(String.class, "region", "EU")
            .bindMulti(PaymentProcessor.class, "CARD", CardProcessor::new)
            .bindMulti(PaymentProcessor.class, "ACH", AchProcessor::new)
            .intercept((m, a, proceed) -> {
                audit.add("before " + m.getName() + Arrays.toString(a));
                Object r = proceed.get();
                audit.add("after " + r);
                return r;
            });
        // Multibound processors are not proxied by get(); wrap them by binding through get() to show interception:
        inj.bind(Key.of(PaymentProcessor.class, "CARD"), CardProcessor::new);
        PaymentProcessor audited = inj.get(Key.of(PaymentProcessor.class, "CARD"));
        System.out.println(audited.pay(500));
        PaymentRouter r = inj.get(PaymentRouter.class);
        System.out.println(r.route("ACH", 1200));
        System.out.println(inj.getMap(PaymentProcessor.class).keySet());
        System.out.println(audit);
        try { r.route("WIRE", 1); } catch (IllegalArgumentException e) { System.out.println(e.getMessage()); }
        System.out.println(inj.get(PaymentRouter.class) == r);
        try { inj.get(Clock.class); } catch (IllegalStateException e) { System.out.println(e.getMessage()); }
    }
}
