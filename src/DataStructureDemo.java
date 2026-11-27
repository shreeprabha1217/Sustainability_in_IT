import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Demo 1: The wrong data structure.
 *
 * Scenario: an order service rejects orders from blocked users.
 * BEFORE keeps the blocked user ids in a List, so every check scans the list (O(n)).
 * AFTER keeps them in a HashSet, so every check is a hash lookup (O(1)).
 *
 * Run (Java 21+):   java src/DataStructureDemo.java
 * Bigger load:      java src/DataStructureDemo.java 50000
 */
public class DataStructureDemo {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    public static void main(String[] args) {
        int size = args.length > 0 ? Integer.parseInt(args[0]) : 20_000;

        List<Long> blockedUsers = loadBlockedUsers(size);
        List<Order> orders = loadOrders(size);

        System.out.println("=== Demo 1: The wrong data structure ===");
        System.out.printf("Blocked users: %,d | Orders to check: %,d%n%n", size, size);

        // BEFORE: List.contains walks the list on every call
        List<Long> blockedList = new ArrayList<>(blockedUsers);
        Result before = measure(() -> countRejected(orders, blockedList));

        // AFTER: HashSet.contains is a hash lookup
        Set<Long> blockedSet = new HashSet<>(blockedUsers);
        Result after = measure(() -> countRejected(orders, blockedSet));

        if (before.rejected != after.rejected) {
            throw new IllegalStateException("Both versions must give the same answer");
        }

        System.out.printf("BEFORE (ArrayList): %10.2f ms CPU   rejected=%d%n", before.cpuMs, before.rejected);
        System.out.printf("AFTER  (HashSet)  : %10.2f ms CPU   rejected=%d%n", after.cpuMs, after.rejected);
        System.out.printf("%nSame result, about %.0fx less CPU time.%n", before.cpuMs / after.cpuMs);
        System.out.println("Less CPU time means less energy for every request.");
    }

    /** The business logic is identical in both versions. Only the collection type changes. */
    static int countRejected(List<Order> orders, Collection<Long> blockedUsers) {
        int rejected = 0;
        for (Order order : orders) {
            if (blockedUsers.contains(order.userId())) {
                rejected++;
            }
        }
        return rejected;
    }

    // ---------- measurement helpers ----------

    record Result(double cpuMs, int rejected) {}

    interface Work { int run(); }

    /** Warms up the JIT, then returns the best of 5 runs, measured as CPU time of this thread. */
    static Result measure(Work work) {
        int answer = 0;
        for (int i = 0; i < 3; i++) answer = work.run();      // warm-up
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 5; i++) {
            long start = THREADS.getCurrentThreadCpuTime();
            answer = work.run();
            best = Math.min(best, THREADS.getCurrentThreadCpuTime() - start);
        }
        return new Result(best / 1_000_000.0, answer);
    }

    // ---------- sample data ----------

    record Order(long id, long userId) {}

    static List<Long> loadBlockedUsers(int size) {
        List<Long> ids = new ArrayList<>(size);
        for (long i = 0; i < size; i++) ids.add(i * 2);        // even user ids are blocked
        return ids;
    }

    static List<Order> loadOrders(int size) {
        Random random = new Random(42);                        // fixed seed: same data every run
        List<Order> orders = new ArrayList<>(size);
        for (long i = 0; i < size; i++) orders.add(new Order(i, random.nextInt(size * 4)));
        return orders;
    }
}
