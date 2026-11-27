import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demo 2: The N+1 query problem.
 *
 * Scenario: show every order with its customer's name.
 * BEFORE loads the orders (1 query) and then loads each customer separately (N queries).
 * AFTER loads orders and customers together with a join (1 query).
 *
 * In a real Spring Boot / JPA app, BEFORE is what lazy loading does:
 *
 *     List<Order> orders = orderRepo.findAll();          // 1 query
 *     for (Order o : orders) o.getCustomer().getName();  // +1 query per order
 *
 * and AFTER is a fetch join:
 *
 *     @Query("select o from Order o join fetch o.customer")
 *     List<Order> findAllWithCustomer();                 // 1 query
 *
 * To keep the demo free of setup, the database is simulated: each query costs one
 * network round trip (default 2 ms) and a little CPU, and every query is counted.
 *
 * Run (Java 21+):   java src/NPlusOneDemo.java
 * More orders:      java src/NPlusOneDemo.java 500
 */
public class NPlusOneDemo {

    public static void main(String[] args) throws InterruptedException {
        int orderCount = args.length > 0 ? Integer.parseInt(args[0]) : 100;
        FakeDatabase db = new FakeDatabase(orderCount, 2);

        System.out.println("=== Demo 2: The N+1 query problem ===");
        System.out.printf("Orders: %d | Simulated round trip per query: 2 ms%n%n", orderCount);

        // ---------- BEFORE: 1 query for orders + 1 query per customer ----------
        db.resetCounter();
        long start = System.nanoTime();
        List<String> lines = new ArrayList<>();
        for (Order order : db.findAllOrders()) {
            Customer customer = db.findCustomerById(order.customerId());   // N extra queries
            lines.add(order.id() + " -> " + customer.name());
        }
        long beforeMs = (System.nanoTime() - start) / 1_000_000;
        int beforeQueries = db.queryCount();

        // ---------- AFTER: 1 query with a join ----------
        db.resetCounter();
        start = System.nanoTime();
        List<String> joinedLines = new ArrayList<>();
        for (OrderWithCustomer row : db.findAllOrdersWithCustomer()) {
            joinedLines.add(row.orderId() + " -> " + row.customerName());
        }
        long afterMs = (System.nanoTime() - start) / 1_000_000;
        int afterQueries = db.queryCount();

        if (!lines.equals(joinedLines)) {
            throw new IllegalStateException("Both versions must give the same answer");
        }

        System.out.printf("BEFORE (N+1)      : %4d %-7s  %5d ms%n", beforeQueries, beforeQueries == 1 ? "query" : "queries", beforeMs);
        System.out.printf("AFTER  (join)     : %4d %-7s  %5d ms%n", afterQueries, afterQueries == 1 ? "query" : "queries", afterMs);
        System.out.printf("%nSame result, %d fewer queries.%n", beforeQueries - afterQueries);
        System.out.println("Every query costs CPU on the app, the network and the database.");
    }

    // ---------- simulated database ----------

    record Customer(long id, String name) {}
    record Order(long id, long customerId) {}
    record OrderWithCustomer(long orderId, String customerName) {}

    static class FakeDatabase {
        private final Map<Long, Customer> customers = new HashMap<>();
        private final List<Order> orders = new ArrayList<>();
        private final AtomicInteger queries = new AtomicInteger();
        private final long roundTripMs;

        FakeDatabase(int orderCount, long roundTripMs) {
            this.roundTripMs = roundTripMs;
            for (long i = 1; i <= orderCount; i++) {
                customers.put(i, new Customer(i, "Customer-" + i));
                orders.add(new Order(1000 + i, i));
            }
        }

        /** SELECT * FROM orders */
        List<Order> findAllOrders() throws InterruptedException {
            query();
            return new ArrayList<>(orders);
        }

        /** SELECT * FROM customers WHERE id = ? */
        Customer findCustomerById(long id) throws InterruptedException {
            query();
            return customers.get(id);
        }

        /** SELECT o.id, c.name FROM orders o JOIN customers c ON c.id = o.customer_id */
        List<OrderWithCustomer> findAllOrdersWithCustomer() throws InterruptedException {
            query();
            List<OrderWithCustomer> rows = new ArrayList<>();
            for (Order o : orders) rows.add(new OrderWithCustomer(o.id(), customers.get(o.customerId()).name()));
            return rows;
        }

        private void query() throws InterruptedException {
            queries.incrementAndGet();
            Thread.sleep(roundTripMs);   // network round trip + query parsing on the database
        }

        int queryCount() { return queries.get(); }
        void resetCounter() { queries.set(0); }
    }
}
