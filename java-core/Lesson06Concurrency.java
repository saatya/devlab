// Run:  java Lesson06Concurrency.java
// Concurrency: running work in parallel safely. Spring handles most of it for you,
// but you MUST understand races, thread pools, and CompletableFuture to debug production.

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

public class Lesson06Concurrency {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    static int unsafeCounter = 0;
    static int lockedCounter = 0;
    static final Object LOCK = new Object();

    static void runInParallel(Runnable task, int threads, int times) throws InterruptedException {
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {   // Java 21: ExecutorService is AutoCloseable
            for (int i = 0; i < times; i++) pool.submit(task);
        }   // close() waits for all tasks to finish
    }

    static String slowLookup(String id, long millis) {
        try { Thread.sleep(millis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return "price-of-" + id;
    }

    public static void main(String[] args) throws Exception {
        System.out.println("== Race condition ==");
        runInParallel(() -> { for (int i = 0; i < 1000; i++) unsafeCounter++; }, 8, 50);
        System.out.println("  unsafe counter = " + unsafeCounter + " (expected 50000; usually LESS: lost updates)");

        AtomicInteger atomic = new AtomicInteger();
        runInParallel(() -> { for (int i = 0; i < 1000; i++) atomic.incrementAndGet(); }, 8, 50);
        check(atomic.get() == 50_000, "AtomicInteger: lock-free and correct");

        runInParallel(() -> { for (int i = 0; i < 1000; i++) synchronized (LOCK) { lockedCounter++; } }, 8, 50);
        check(lockedCounter == 50_000, "synchronized block: one thread at a time");

        var lock = new ReentrantLock();
        int[] box = {0};
        runInParallel(() -> { lock.lock(); try { box[0]++; } finally { lock.unlock(); } }, 4, 100);
        check(box[0] == 100, "ReentrantLock: always unlock in finally");

        Map<String, Integer> hits = new ConcurrentHashMap<>();
        runInParallel(() -> hits.merge("home", 1, Integer::sum), 8, 1000);
        check(hits.get("home") == 1000, "ConcurrentHashMap.merge is atomic per key");

        System.out.println("== Virtual threads (Java 21): thousands of blocking tasks, cheaply ==");
        long start = System.nanoTime();
        try (var vexec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<java.util.concurrent.Future<String>> fs = new ArrayList<>();
            for (int i = 0; i < 10_000; i++) { int n = i; fs.add(vexec.submit(() -> slowLookup("x" + n, 100))); }
            for (var f : fs) f.get();
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        check(ms < 5000, "10,000 tasks each sleeping 100ms finished in " + ms + "ms (not 1000s)");

        System.out.println("== CompletableFuture: call services in parallel, combine results ==");
        try (ExecutorService io = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<String> price = CompletableFuture.supplyAsync(() -> slowLookup("A", 200), io);
            CompletableFuture<String> stock = CompletableFuture.supplyAsync(() -> slowLookup("B", 200), io);
            long t0 = System.nanoTime();
            String combined = price.thenCombine(stock, (p, s) -> p + "|" + s).get(2, TimeUnit.SECONDS);
            long took = (System.nanoTime() - t0) / 1_000_000;
            check(combined.equals("price-of-A|price-of-B") && took < 390, "two 200ms calls in parallel took " + took + "ms");

            CompletableFuture<String> tooSlow = CompletableFuture.supplyAsync(() -> slowLookup("C", 2000), io);
            try { tooSlow.get(100, TimeUnit.MILLISECONDS); check(false, "should time out"); }
            catch (TimeoutException e) { check(true, "ALWAYS put a timeout on waiting"); }

            String recovered = CompletableFuture.<String>supplyAsync(() -> { throw new IllegalStateException("down"); }, io)
                    .exceptionally(ex -> "fallback").get();
            check(recovered.equals("fallback"), "exceptionally() = fallback value on failure");
        }
        System.out.println("ALL CHECKS PASSED");
    }
}
