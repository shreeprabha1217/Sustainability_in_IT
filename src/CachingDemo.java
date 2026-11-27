import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Demo 3: Missing caching.
 *
 * Scenario: a popular product page is opened 1,000 times. The product rarely changes.
 * BEFORE goes to the database on every request.
 * AFTER keeps the product in a small in-memory cache that expires after 10 minutes.
 *
 * In a real Spring Boot app, AFTER is one annotation plus Caffeine:
 *
 *     @Cacheable("products")
 *     public Product getProduct(long id) { return productRepo.findById(id).orElseThrow(); }
 *
 *     # application.properties
 *     spring.cache.type=caffeine
 *     spring.cache.caffeine.spec=maximumSize=10000,expireAfterWrite=10m
 *
 * To keep the demo free of setup, the cache below is a tiny hand-written version of
 * what Caffeine does, and the database is simulated (default 2 ms per query).
 *
 * Run (Java 21+):   java src/CachingDemo.java
 * More requests:    java src/CachingDemo.java 5000
 */
public class CachingDemo {

    public static void main(String[] args) throws Exception {
        int requests = args.length > 0 ? Integer.parseInt(args[0]) : 1_000;
        ProductDatabase db = new ProductDatabase(2);

        System.out.println("=== Demo 3: Missing caching ===");
        System.out.printf("Requests for the same popular product: %,d | Simulated query: 2 ms%n%n", requests);

        // ---------- BEFORE: database on every request ----------
        ProductService noCache = new ProductService(db::findById);
        db.resetCounter();
        long start = System.nanoTime();
        for (int i = 0; i < requests; i++) noCache.getProduct(42);
        long beforeMs = (System.nanoTime() - start) / 1_000_000;
        int beforeCalls = db.callCount();

        // ---------- AFTER: cache with a 10-minute expiry ----------
        ExpiringCache<Long, Product> cache = new ExpiringCache<>(Duration.ofMinutes(10), 10_000);
        ProductService withCache = new ProductService(id -> cache.get(id, db::findById));
        db.resetCounter();
        start = System.nanoTime();
        for (int i = 0; i < requests; i++) withCache.getProduct(42);
        long afterMs = (System.nanoTime() - start) / 1_000_000;
        int afterCalls = db.callCount();

        System.out.printf("BEFORE (no cache) : %,6d database calls   %6d ms%n", beforeCalls, beforeMs);
        System.out.printf("AFTER  (cache)    : %,6d %-14s   %6d ms%n", afterCalls, afterCalls == 1 ? "database call" : "database calls", afterMs);
        System.out.printf("%nSame product returned, %,d fewer database calls.%n", beforeCalls - afterCalls);
        System.out.println("Cache only data that may be slightly stale, and always set an expiry and a size limit.");
    }

    // ---------- application code ----------

    record Product(long id, String name, double price) {}

    static class ProductService {
        private final Function<Long, Product> loader;
        ProductService(Function<Long, Product> loader) { this.loader = loader; }
        Product getProduct(long id) { return loader.apply(id); }
    }

    // ---------- a tiny cache with expiry and a size limit (what Caffeine gives you) ----------

    static class ExpiringCache<K, V> {
        private record Entry<V>(V value, long expiresAtNanos) {}

        private final Map<K, Entry<V>> entries = new ConcurrentHashMap<>();
        private final long ttlNanos;
        private final int maxSize;

        ExpiringCache(Duration ttl, int maxSize) {
            this.ttlNanos = ttl.toNanos();
            this.maxSize = maxSize;
        }

        V get(K key, Function<K, V> loader) {
            long now = System.nanoTime();
            Entry<V> entry = entries.get(key);
            if (entry != null && now < entry.expiresAtNanos()) {
                return entry.value();                       // cache hit: no database work
            }
            V value = loader.apply(key);                    // cache miss: load once
            if (entries.size() >= maxSize) entries.clear(); // crude size limit; Caffeine evicts smarter
            entries.put(key, new Entry<>(value, now + ttlNanos));
            return value;
        }
    }

    // ---------- simulated database ----------

    static class ProductDatabase {
        private final AtomicInteger calls = new AtomicInteger();
        private final long queryMs;

        ProductDatabase(long queryMs) { this.queryMs = queryMs; }

        /** SELECT * FROM products WHERE id = ? */
        Product findById(long id) {
            calls.incrementAndGet();
            try {
                Thread.sleep(queryMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return new Product(id, "Bamboo Water Bottle", 499.0);
        }

        int callCount() { return calls.get(); }
        void resetCounter() { calls.set(0); }
    }
}
