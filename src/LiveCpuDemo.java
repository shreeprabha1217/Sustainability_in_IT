import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/**
 * Live CPU demo: the same traffic handled by poor code and by optimised code.
 *
 * The program simulates a steady stream of requests (default 20 per second).
 * Each request checks a batch of orders against a list of blocked users.
 *
 *   Phase 1 (BEFORE): blocked users kept in an ArrayList   -> contains() scans the list
 *   Phase 2 (AFTER) : blocked users kept in a HashSet       -> contains() is a hash lookup
 *
 * Every second it prints a live bar showing how much of one CPU core the work used.
 * Same requests, same answers, very different CPU.
 *
 * Run (Java 21+):            java src/LiveCpuDemo.java
 * Custom load and duration:  java src/LiveCpuDemo.java <requestsPerSecond> <secondsPerPhase>
 *                            java src/LiveCpuDemo.java 30 8
 *
 * Tip: open Task Manager (Windows) or Activity Monitor (Mac) next to the terminal.
 * You will see the java process jump during BEFORE and drop during AFTER.
 */
public class LiveCpuDemo {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final int BLOCKED_USERS = 20_000;
    private static final int ORDERS_PER_REQUEST = 1_000;
    private static final int BAR_WIDTH = 40;

    public static void main(String[] args) throws InterruptedException {
        int requestsPerSecond = args.length > 0 ? Integer.parseInt(args[0]) : 20;
        int secondsPerPhase = args.length > 1 ? Integer.parseInt(args[1]) : 10;

        List<Long> blocked = new ArrayList<>();
        for (long i = 0; i < BLOCKED_USERS; i++) blocked.add(i * 2);
        long[][] requests = buildRequests(requestsPerSecond);

        List<Long> blockedList = new ArrayList<>(blocked);
        HashSet<Long> blockedSet = new HashSet<>(blocked);

        // warm up the JIT so the first seconds are fair to both versions
        for (int i = 0; i < 3; i++) { handle(requests[0], blockedList); handle(requests[0], blockedSet); }

        System.out.println("=== Live CPU demo: same traffic, different code ===");
        System.out.printf("Traffic: %d requests/second | %,d orders per request | %,d blocked users%n",
                requestsPerSecond, ORDERS_PER_REQUEST, BLOCKED_USERS);
        System.out.println("Bar = share of ONE CPU core used to handle the traffic\n");

        Summary before = runPhase("BEFORE (ArrayList)", blockedList, requests, secondsPerPhase);
        System.out.println();
        Summary after = runPhase("AFTER  (HashSet)  ", blockedSet, requests, secondsPerPhase);

        System.out.println("\n--------------------------------------------------------------");
        System.out.printf("BEFORE average CPU: %5.1f%% of a core   requests handled: %d%n", before.avgCpu, before.handled);
        System.out.printf("AFTER  average CPU: %5.1f%% of a core   requests handled: %d%n", after.avgCpu, after.handled);
        if (after.avgCpu > 0) {
            System.out.printf("Same work with about %.0fx less CPU.%n", before.avgCpu / Math.max(after.avgCpu, 0.1));
        }
        System.out.println("Less CPU for the same traffic = fewer servers, lower bills, less carbon.");
    }

    record Summary(double avgCpu, int handled) {}

    /** Handles the given traffic for N seconds and prints one CPU bar per second. */
    static Summary runPhase(String label, Collection<Long> blocked, long[][] requests, int seconds)
            throws InterruptedException {
        double totalCpu = 0;
        int handled = 0;
        for (int s = 1; s <= seconds; s++) {
            long wallStart = System.nanoTime();
            long cpuStart = THREADS.getCurrentThreadCpuTime();

            for (long[] request : requests) {
                handle(request, blocked);
                handled++;
                if (System.nanoTime() - wallStart > 1_000_000_000L) break;   // could not keep up
            }

            long cpuUsed = THREADS.getCurrentThreadCpuTime() - cpuStart;
            long wallUsed = System.nanoTime() - wallStart;
            if (wallUsed < 1_000_000_000L) Thread.sleep((1_000_000_000L - wallUsed) / 1_000_000);

            double cpuPercent = Math.min(100.0, cpuUsed / 10_000_000.0);   // ns per 1 s -> %
            totalCpu += cpuPercent;
            System.out.printf("%s  %2ds  %s %5.1f%%%n", label, s, bar(cpuPercent), cpuPercent);
        }
        return new Summary(totalCpu / seconds, handled);
    }

    /** One request: count how many orders come from blocked users. Logic identical in both phases. */
    static int handle(long[] userIds, Collection<Long> blocked) {
        int rejected = 0;
        for (long userId : userIds) {
            if (blocked.contains(userId)) rejected++;
        }
        return rejected;
    }

    static String bar(double percent) {
        int filled = (int) Math.round(percent / 100.0 * BAR_WIDTH);
        return "[" + "#".repeat(filled) + ".".repeat(BAR_WIDTH - filled) + "]";
    }

    static long[][] buildRequests(int count) {
        Random random = new Random(42);
        long[][] requests = new long[count][ORDERS_PER_REQUEST];
        for (long[] r : requests)
            for (int i = 0; i < r.length; i++) r[i] = random.nextInt(BLOCKED_USERS * 4);
        return requests;
    }
}
