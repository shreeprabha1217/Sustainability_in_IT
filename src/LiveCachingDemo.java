import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Live caching demo: watch the database load drop.
 *
 * A popular product is requested many times per second (default 50).
 * Every second the program prints a bar showing how many requests reached the database.
 *
 *   BEFORE: every request queries the database          -> full bar every second
 *   AFTER : a cache answers, with a short expiry (5 s)   -> 1 query, then almost nothing,
 *                                                          then 1 refresh when the cache expires
 *
 * The 5-second expiry is only so the refresh is visible during the talk.
 * In production you would use something like 10 minutes (Caffeine: expireAfterWrite=10m).
 *
 * Run (Java 21+):    java src/LiveCachingDemo.java
 * Custom settings:   java src/LiveCachingDemo.java <requestsPerSecond> <secondsPerPhase> <ttlSeconds>
 *                    java src/LiveCachingDemo.java 100 8 3
 */
public class LiveCachingDemo {

    private static final int BAR_WIDTH = 40;
    private static final long QUERY_MS = 2;
    private static int dbCalls = 0;

    public static void main(String[] args) throws InterruptedException {
        int requestsPerSecond = args.length > 0 ? Integer.parseInt(args[0]) : 50;
        int secondsPerPhase = args.length > 1 ? Integer.parseInt(args[1]) : 10;
        int ttlSeconds = args.length > 2 ? Integer.parseInt(args[2]) : 5;

        System.out.println("=== Live caching demo: same popular product, again and again ===");
        System.out.printf("Traffic: %d requests/second | Simulated query: %d ms | Cache expiry: %d s%n",
                requestsPerSecond, QUERY_MS, ttlSeconds);
        System.out.println("Bar = requests per second that reached the DATABASE\n");

        // BEFORE: no cache
        int before = runPhase("BEFORE (no cache)", id -> loadFromDatabase(id), requestsPerSecond, secondsPerPhase);

        System.out.println();

        // AFTER: cache with expiry
        ExpiringCache cache = new ExpiringCache(ttlSeconds * 1_000_000_000L);
        int after = runPhase("AFTER  (cache)   ", id -> cache.get(id, LiveCachingDemo::loadFromDatabase),
                requestsPerSecond, secondsPerPhase);

        int total = requestsPerSecond * secondsPerPhase;
        System.out.println("\n--------------------------------------------------------------");
        System.out.printf("Requests served in each phase: %,d%n", total);
        System.out.printf("BEFORE database calls: %,6d%n", before);
        System.out.printf("AFTER  database calls: %,6d   (%.1f%% of the load)%n", after, after * 100.0 / before);
        System.out.println("Every call we skip saves CPU on the app, the network and the database.");
    }

    /** Serves the traffic for N seconds and prints one database-load bar per second. */
    static int runPhase(String label, Function<Long, String> getProduct, int perSecond, int seconds)
            throws InterruptedException {
        int phaseCalls = 0;
        for (int s = 1; s <= seconds; s++) {
            long secondStart = System.nanoTime();
            int callsBefore = dbCalls;

            for (int r = 0; r < perSecond; r++) getProduct.apply(42L);

            int callsThisSecond = dbCalls - callsBefore;
            phaseCalls += callsThisSecond;
            int hits = perSecond - callsThisSecond;
            String note = label.startsWith("AFTER") && callsThisSecond > 0
                    ? (s == 1 ? "  <- first request loads the cache" : "  <- cache expired, refreshed once")
                    : "";
            System.out.printf("%s  %2ds  DB %s %3d   cache hits %3d%s%n",
                    label, s, bar(callsThisSecond, perSecond), callsThisSecond, hits, note);

            long used = (System.nanoTime() - secondStart) / 1_000_000;
            if (used < 1000) Thread.sleep(1000 - used);
        }
        return phaseCalls;
    }

    /** SELECT * FROM products WHERE id = ?  (simulated) */
    static String loadFromDatabase(long id) {
        dbCalls++;
        try {
            Thread.sleep(QUERY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "Product-" + id;
    }

    /** A tiny cache with an expiry, the core idea behind Caffeine and @Cacheable. */
    static class ExpiringCache {
        private record Entry(String value, long expiresAt) {}
        private final Map<Long, Entry> entries = new ConcurrentHashMap<>();
        private final long ttlNanos;

        ExpiringCache(long ttlNanos) { this.ttlNanos = ttlNanos; }

        String get(long key, Function<Long, String> loader) {
            long now = System.nanoTime();
            Entry e = entries.get(key);
            if (e != null && now < e.expiresAt()) return e.value();   // hit: no database work
            String value = loader.apply(key);                          // miss: load once
            entries.put(key, new Entry(value, now + ttlNanos));
            return value;
        }
    }

    static String bar(int value, int max) {
        int filled = value == 0 ? 0 : Math.max(1, (int) Math.round((double) value / max * BAR_WIDTH));
        return "[" + "#".repeat(filled) + ".".repeat(BAR_WIDTH - filled) + "]";
    }
}
