// Run:  java Lesson07DesignPatterns.java
// The patterns you will actually meet in Spring/enterprise code, in small runnable form.
// For each: the PROBLEM it solves, then the code. (Where Spring does it for you, it says so.)

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class Lesson07DesignPatterns {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    // 1. STRATEGY: swap an algorithm at runtime without if/else chains.
    //    Spring: inject List<PricingStrategy> and pick one by key.
    interface ShippingCost { BigDecimal cost(BigDecimal weightKg); }
    static final Map<String, ShippingCost> SHIPPING = Map.of(
            "standard", w -> new BigDecimal("5").add(w),
            "express", w -> new BigDecimal("15").add(w.multiply(new BigDecimal("2"))));

    // 2. FACTORY: one place decides WHICH class to create.
    interface Parser { String parse(String raw); }
    static Parser parserFor(String contentType) {
        return switch (contentType) {
            case "json" -> raw -> "json:" + raw;
            case "csv" -> raw -> "csv:" + raw;
            default -> throw new IllegalArgumentException("unsupported " + contentType);
        };
    }

    // 3. BUILDER: readable construction of objects with many optional fields.
    record HttpRequest(String url, String method, Map<String, String> headers, int timeoutMs) {
        static Builder builder(String url) { return new Builder(url); }
        static class Builder {
            private final String url;
            private String method = "GET";
            private final Map<String, String> headers = new HashMap<>();
            private int timeoutMs = 3000;
            Builder(String url) { this.url = url; }
            Builder method(String m) { this.method = m; return this; }   // return this => chaining
            Builder header(String k, String v) { headers.put(k, v); return this; }
            Builder timeoutMs(int t) { this.timeoutMs = t; return this; }
            HttpRequest build() { return new HttpRequest(url, method, Map.copyOf(headers), timeoutMs); }
        }
    }

    // 4. SINGLETON: exactly one instance. In Spring every bean is a singleton by default,
    //    so you almost never hand-write this. If you must: use an enum.
    enum IdGenerator {
        INSTANCE;
        private long next = 1;
        synchronized long nextId() { return next++; }
    }

    // 5. OBSERVER (publish/subscribe): decouple "something happened" from "who reacts".
    //    Spring: ApplicationEventPublisher + @EventListener. At scale: Kafka.
    record OrderPlaced(String orderId) { }
    static class EventBus {
        private final List<java.util.function.Consumer<OrderPlaced>> listeners = new ArrayList<>();
        void subscribe(java.util.function.Consumer<OrderPlaced> l) { listeners.add(l); }
        void publish(OrderPlaced e) { listeners.forEach(l -> l.accept(e)); }
    }

    // 6. DECORATOR: add behaviour (caching, logging, retry) around an object without changing it.
    //    Spring AOP (@Cacheable, @Transactional) is decorators generated for you via proxies.
    interface PriceService { BigDecimal price(String sku); }
    static class CachingPriceService implements PriceService {
        private final PriceService delegate;
        private final Map<String, BigDecimal> cache = new HashMap<>();
        int misses = 0;
        CachingPriceService(PriceService delegate) { this.delegate = delegate; }
        public BigDecimal price(String sku) {
            return cache.computeIfAbsent(sku, k -> { misses++; return delegate.price(k); });
        }
    }

    // 7. ADAPTER: make an incompatible API fit the interface you need.
    //    Our order-service's HttpInventoryClient adapts a REST API to the InventoryClient interface.
    static class LegacyPricing { double getPriceInCents(String code) { return 1999; } }
    static class LegacyPricingAdapter implements PriceService {
        private final LegacyPricing legacy = new LegacyPricing();
        public BigDecimal price(String sku) { return BigDecimal.valueOf(legacy.getPriceInCents(sku)).movePointLeft(2); }
    }

    // 8. RETRY with backoff (resilience): wrap flaky remote calls. Only retry SAFE (idempotent) operations!
    static <T> T retry(Supplier<T> call, int attempts, long backoffMs) throws InterruptedException {
        RuntimeException last = null;
        for (int i = 1; i <= attempts; i++) {
            try { return call.get(); }
            catch (RuntimeException e) { last = e; Thread.sleep(backoffMs * i); }   // linear backoff
        }
        throw last;
    }

    public static void main(String[] args) throws Exception {
        check(SHIPPING.get("express").cost(new BigDecimal("2")).compareTo(new BigDecimal("19")) == 0, "strategy");
        check(parserFor("csv").parse("a,b").equals("csv:a,b"), "factory");

        HttpRequest req = HttpRequest.builder("https://api/x").method("POST").header("X-Id", "1").build();
        check(req.method().equals("POST") && req.timeoutMs() == 3000, "builder with defaults");

        check(IdGenerator.INSTANCE.nextId() == 1 && IdGenerator.INSTANCE.nextId() == 2, "enum singleton");

        var bus = new EventBus();
        List<String> emails = new ArrayList<>(), audits = new ArrayList<>();
        bus.subscribe(e -> emails.add("mail " + e.orderId()));
        bus.subscribe(e -> audits.add("audit " + e.orderId()));
        bus.publish(new OrderPlaced("o-1"));
        check(emails.size() == 1 && audits.size() == 1, "observer: publisher doesn't know its listeners");

        var cached = new CachingPriceService(sku -> new BigDecimal("9.99"));
        cached.price("A"); cached.price("A"); cached.price("B");
        check(cached.misses == 2, "decorator added caching transparently");

        check(new LegacyPricingAdapter().price("X").compareTo(new BigDecimal("19.99")) == 0, "adapter");

        int[] calls = {0};
        String r = retry(() -> { if (++calls[0] < 3) throw new IllegalStateException("flaky"); return "ok"; }, 5, 10);
        check(r.equals("ok") && calls[0] == 3, "retry succeeded on the 3rd attempt");

        System.out.println("ALL CHECKS PASSED");
    }
}
