// Auto-pushed at 10:35 IST: model solution (no attempt pushed by 10:30 IST)

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.*;

public class Solution {

    static final class BoundedBlockingQueue<E> {
        private final Queue<E> items = new ArrayDeque<>();
        private final int capacity;
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition notFull = lock.newCondition();
        private final Condition notEmpty = lock.newCondition();

        BoundedBlockingQueue(int capacity) {
            if (capacity <= 0) throw new IllegalArgumentException("capacity must be > 0");
            this.capacity = capacity;
        }

        public void put(E e) throws InterruptedException {
            if (e == null) throw new NullPointerException();
            lock.lockInterruptibly();
            try {
                while (items.size() == capacity) notFull.await();   // loop guards spurious wakeups
                items.add(e);
                notEmpty.signal();
            } finally { lock.unlock(); }
        }

        public E take() throws InterruptedException {
            lock.lockInterruptibly();
            try {
                while (items.isEmpty()) notEmpty.await();
                E e = items.poll();
                notFull.signal();
                return e;
            } finally { lock.unlock(); }
        }

        /** Returns null on timeout. */
        public E poll(long timeout, TimeUnit unit) throws InterruptedException {
            long nanos = unit.toNanos(timeout);
            lock.lockInterruptibly();
            try {
                while (items.isEmpty()) {
                    if (nanos <= 0) return null;
                    nanos = notEmpty.awaitNanos(nanos);
                }
                E e = items.poll();
                notFull.signal();
                return e;
            } finally { lock.unlock(); }
        }

        public int size() {
            lock.lock();
            try { return items.size(); } finally { lock.unlock(); }
        }
    }

    public static void main(String[] args) throws Exception {
        BoundedBlockingQueue<Integer> q = new BoundedBlockingQueue<>(5);
        int producers = 4, consumers = 4, perProducer = 10_000;
        AtomicLong sum = new AtomicLong();
        ExecutorService pool = Executors.newFixedThreadPool(producers + consumers);
        CountDownLatch done = new CountDownLatch(producers);

        for (int p = 0; p < producers; p++) {
            pool.submit(() -> {
                try { for (int i = 1; i <= perProducer; i++) q.put(i); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                finally { done.countDown(); }
            });
        }
        for (int c = 0; c < consumers; c++) {
            pool.submit(() -> {
                try {
                    while (true) {
                        Integer v = q.poll(200, TimeUnit.MILLISECONDS);
                        if (v == null && done.getCount() == 0) return; // drained
                        if (v != null) sum.addAndGet(v);
                    }
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
        }
        pool.shutdown();
        if (!pool.awaitTermination(30, TimeUnit.SECONDS)) throw new IllegalStateException("hung");
        long expected = (long) producers * perProducer * (perProducer + 1) / 2;
        System.out.println("sum=" + sum.get() + " expected=" + expected + " ok=" + (sum.get() == expected));
        if (sum.get() != expected) System.exit(1);
    }
}
