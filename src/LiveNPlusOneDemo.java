import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Live N+1 demo: watch the SQL scroll.
 *
 * Loads one page that shows 100 orders with their customer names, and prints every
 * SQL statement as it is sent, just like Hibernate's SQL log (spring.jpa.show-sql=true).
 *
 *   BEFORE: 1 query for the orders + 1 query per customer  -> a wall of SQL
 *   AFTER : 1 query with a join                            -> a single line
 *
 * The database is simulated: each query costs one round trip (default 10 ms, so the
 * scrolling is easy to follow on a projector).
 *
 * Run (Java 21+):              java src/LiveNPlusOneDemo.java
 * Custom orders / round trip:  java src/LiveNPlusOneDemo.java <orders> <roundTripMs>
 *                              java src/LiveNPlusOneDemo.java 200 5
 */
public class LiveNPlusOneDemo {

    private static final int BAR_WIDTH = 40;
    private static int queryCount = 0;
    private static long roundTripMs;

    public static void main(String[] args) throws InterruptedException {
        int orderCount = args.length > 0 ? Integer.parseInt(args[0]) : 100;
        roundTripMs = args.length > 1 ? Long.parseLong(args[1]) : 10;

        Map<Long, String> customers = new HashMap<>();
        List<long[]> orders = new ArrayList<>();               // {orderId, customerId}
        for (long i = 1; i <= orderCount; i++) {
            customers.put(i, "Customer-" + i);
            orders.add(new long[]{1000 + i, i});
        }

        System.out.println("=== Live N+1 demo: one page, " + orderCount + " orders ===\n");
        pause(1500);

        // ---------------- BEFORE ----------------
        System.out.println(">>> BEFORE: lazy loading (findAll + getCustomer() in a loop)\n");
        pause(1000);
        queryCount = 0;
        long start = System.nanoTime();
        sql("select o.id, o.customer_id from orders o");
        List<String> page = new ArrayList<>();
        for (long[] order : orders) {
            sql("select c.id, c.name from customers c where c.id = " + order[1]);
            page.add(order[0] + " -> " + customers.get(order[1]));
        }
        long beforeMs = (System.nanoTime() - start) / 1_000_000;
        int beforeQueries = queryCount;
        System.out.printf("%n    %d queries, %d ms for ONE page%n%n", beforeQueries, beforeMs);
        pause(2500);

        // ---------------- AFTER ----------------
        System.out.println(">>> AFTER: join fetch (one query)\n");
        pause(1000);
        queryCount = 0;
        start = System.nanoTime();
        sql("select o.id, c.name from orders o join customers c on c.id = o.customer_id");
        List<String> joinedPage = new ArrayList<>();
        for (long[] order : orders) joinedPage.add(order[0] + " -> " + customers.get(order[1]));
        long afterMs = (System.nanoTime() - start) / 1_000_000;
        int afterQueries = queryCount;
        System.out.printf("%n    %d query, %d ms for ONE page%n", afterQueries, afterMs);

        if (!page.equals(joinedPage)) throw new IllegalStateException("Both versions must show the same page");
        pause(1500);

        // ---------------- SUMMARY ----------------
        System.out.println("\n--------------------------------------------------------------");
        System.out.println("Database queries for one page:");
        System.out.printf("BEFORE  %s %4d%n", bar(beforeQueries, beforeQueries), beforeQueries);
        System.out.printf("AFTER   %s %4d%n", bar(afterQueries, beforeQueries), afterQueries);
        System.out.println("\nNow multiply by every user opening this page, all day.");
        System.out.printf("1,000 page views = %,d queries BEFORE vs %,d queries AFTER.%n",
                beforeQueries * 1000, afterQueries * 1000);
    }

    /** Prints the SQL like Hibernate's log, then waits for the simulated round trip. */
    static void sql(String statement) throws InterruptedException {
        queryCount++;
        System.out.printf("  Hibernate: %s%n", statement);
        Thread.sleep(roundTripMs);
    }

    static String bar(int value, int max) {
        int filled = value == 0 ? 0 : Math.max(1, (int) Math.round((double) value / max * BAR_WIDTH));
        return "[" + "#".repeat(filled) + ".".repeat(BAR_WIDTH - filled) + "]";
    }

    static void pause(long ms) throws InterruptedException { Thread.sleep(ms); }
}
