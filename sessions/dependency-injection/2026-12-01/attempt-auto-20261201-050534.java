// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.lang.annotation.*;
import java.lang.reflect.*;
import java.util.*;

public class Solution {
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.CONSTRUCTOR) @interface Inject {}
    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.TYPE) @interface Singleton {}

    static class DiException extends RuntimeException {
        DiException(String m) { super(m); }
    }

    static class Container {
        private final Map<Class<?>, Class<?>> bindings = new HashMap<>();
        private final Map<Class<?>, Object> singletons = new HashMap<>();
        // Types currently being constructed on this resolution path (cycle detection)
        private final Deque<Class<?>> resolving = new ArrayDeque<>();

        <T> void bind(Class<T> type, Class<? extends T> impl) { bindings.put(type, impl); }

        synchronized <T> T get(Class<T> type) { return type.cast(resolve(type)); }

        private Object resolve(Class<?> type) {
            Class<?> impl = bindings.getOrDefault(type, type);
            if (impl.isInterface() || Modifier.isAbstract(impl.getModifiers()))
                throw new DiException("No binding for " + type.getName());
            boolean singleton = impl.isAnnotationPresent(Singleton.class);
            if (singleton && singletons.containsKey(impl)) return singletons.get(impl);

            if (resolving.contains(impl)) {
                StringBuilder sb = new StringBuilder();
                for (Iterator<Class<?>> it = resolving.descendingIterator(); it.hasNext();)
                    sb.append(it.next().getSimpleName()).append(" -> ");
                throw new DiException("Circular dependency: " + sb + impl.getSimpleName());
            }
            resolving.push(impl);
            try {
                Constructor<?> ctor = findCtor(impl);
                Class<?>[] params = ctor.getParameterTypes();
                Object[] args = new Object[params.length];
                for (int i = 0; i < params.length; i++) args[i] = resolve(params[i]);
                ctor.setAccessible(true);
                Object instance = ctor.newInstance(args);
                if (singleton) singletons.put(impl, instance);
                return instance;
            } catch (ReflectiveOperationException e) {
                throw new DiException("Cannot instantiate " + impl.getName() + ": " + e);
            } finally {
                resolving.pop();
            }
        }

        private Constructor<?> findCtor(Class<?> impl) {
            Constructor<?> found = null;
            for (Constructor<?> c : impl.getDeclaredConstructors()) {
                if (c.isAnnotationPresent(Inject.class)) {
                    if (found != null) throw new DiException("Multiple @Inject constructors in " + impl.getName());
                    found = c;
                }
            }
            if (found != null) return found;
            try { return impl.getDeclaredConstructor(); }
            catch (NoSuchMethodException e) {
                throw new DiException("No @Inject or no-arg constructor in " + impl.getName());
            }
        }
    }

    // ---- demo domain ----
    interface PaymentGateway { String pay(int cents); }
    @Singleton static class CardGateway implements PaymentGateway {
        public String pay(int cents) { return "card:" + cents; }
    }
    @Singleton static class AuditLog { }
    static class PaymentService {
        final PaymentGateway gw; final AuditLog log;
        @Inject PaymentService(PaymentGateway gw, AuditLog log) { this.gw = gw; this.log = log; }
    }
    static class A { @Inject A(B b) {} }
    static class B { @Inject B(A a) {} }

    public static void main(String[] args) {
        Container c = new Container();
        c.bind(PaymentGateway.class, CardGateway.class);
        PaymentService s1 = c.get(PaymentService.class), s2 = c.get(PaymentService.class);
        System.out.println(s1.gw.pay(500));
        System.out.println("service new each time: " + (s1 != s2));
        System.out.println("singleton shared: " + (s1.gw == s2.gw && s1.log == s2.log));
        try { c.get(A.class); } catch (DiException e) { System.out.println(e.getMessage()); }
        try { new Container().get(PaymentGateway.class); } catch (DiException e) { System.out.println(e.getMessage()); }
    }
}
