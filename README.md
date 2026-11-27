# Efficient Backend Design Is Green Design

Demo code for the talk **"Efficient Backend Design Is Green Design: Cutting CPU, Cost and Carbon"** by **Shreeprabha N**, Sustainability in IT Meetup.

Every wasted CPU cycle in a backend uses energy. These three small Java programs each show a common source of waste, the fix, and the measured difference.

## Requirements

- Java 21 or newer
- Nothing else. No Maven, no Gradle, no database, no internet connection.

Each demo is a single file, so Java can run it directly without compiling first.

## Visual dashboard (recommended for the talk)

```
java src/GreenDemoDashboard.java
```

Opens one window with three tabs and live charts. Pure Java Swing, nothing to install.

| Tab | What you see |
|---|---|
| 1. Data structure | Live CPU line chart. Red (ArrayList) around 30% of a core, green (HashSet) near 0%. Drag the traffic slider up and the red line hits 100% and falls behind. |
| 2. N+1 queries | A bar climbing to 101 queries while the SQL log scrolls, then a single join query. |
| 3. Caching | Database calls per second: full red bars without a cache, green bars at 0 with a cache, plus one refresh when it expires. |

In each tab, click **Run BEFORE**, explain, then click **Run AFTER**. The window warms up the JVM for a few seconds when it opens, so wait until the buttons are enabled.

To rehearse, or as a backup on stage, run a tab automatically:

```
java -Ddemo.tab=2 -Ddemo.autorun=true src/GreenDemoDashboard.java
```

## Terminal demos

From the project folder:

```
java src/DataStructureDemo.java
java src/NPlusOneDemo.java
java src/CachingDemo.java
```

Each one accepts an optional number to change the load, for example `java src/DataStructureDemo.java 50000`.

## The demos

### 1. The wrong data structure: `DataStructureDemo.java`

An order service checks every order against a list of blocked users.

| | Code | Cost per check |
|---|---|---|
| Before | `List<Long>` with `contains()` | O(n), scans the whole list |
| After | `HashSet<Long>` with `contains()` | O(1), one hash lookup |

The business logic is identical. Only the collection type changes. The demo measures real CPU time for this thread with `ThreadMXBean`, taking the best of 5 runs after a JIT warm-up.

Sample output:

```
BEFORE (ArrayList):     177.98 ms CPU   rejected=5015
AFTER  (HashSet)  :       0.85 ms CPU   rejected=5015

Same result, about 209x less CPU time.
```

### 2. The N+1 query problem: `NPlusOneDemo.java`

Show 100 orders with their customer names.

| | What happens | Queries |
|---|---|---|
| Before | Load orders, then load each customer separately | 1 + N = 101 |
| After | Load orders and customers together with a join | 1 |

In a real Spring Boot / JPA app, "before" is what lazy loading does by default:

```java
List<Order> orders = orderRepo.findAll();          // 1 query
for (Order o : orders) o.getCustomer().getName();  // +1 query per order
```

and "after" is a fetch join:

```java
@Query("select o from Order o join fetch o.customer")
List<Order> findAllWithCustomer();                 // 1 query
```

The demo simulates the database so it runs anywhere: each query costs one 2 ms round trip, and every query is counted.

Sample output:

```
BEFORE (N+1)      :  101 queries    226 ms
AFTER  (join)     :    1 query        3 ms
```

### 3. Missing caching: `CachingDemo.java`

A popular product is requested 1,000 times, but it rarely changes.

| | What happens | Database calls |
|---|---|---|
| Before | Query the database on every request | 1,000 |
| After | Keep it in memory for 10 minutes | 1 |

In a real Spring Boot app this is one annotation plus Caffeine:

```java
@Cacheable("products")
public Product getProduct(long id) {
    return productRepo.findById(id).orElseThrow();
}
```

```properties
spring.cache.type=caffeine
spring.cache.caffeine.spec=maximumSize=10000,expireAfterWrite=10m
```

The demo includes a tiny hand-written cache with an expiry and a size limit, so you can see what Caffeine does for you.

Sample output:

```
BEFORE (no cache) :  1,000 database calls     2147 ms
AFTER  (cache)    :      1 database call         3 ms
```

Cache only data that can be slightly stale, and always set an expiry and a size limit.

## Live CPU demo: `LiveCpuDemo.java`

The same steady traffic is handled first by the poor code, then by the optimised code. Every second it prints a bar showing how much of one CPU core the work used.

```
java src/LiveCpuDemo.java            # 20 requests/second, 10 seconds per phase
java src/LiveCpuDemo.java 80 5       # heavier traffic, 5 seconds per phase
```

Sample output at 20 requests/second:

```
BEFORE (ArrayList)   1s  [############............................]  30.9%
BEFORE (ArrayList)   2s  [############............................]  28.9%
...
AFTER  (HashSet)     1s  [........................................]   0.2%
AFTER  (HashSet)     2s  [........................................]   0.1%
```

At 80 requests/second the ArrayList version hits 100% of a core and can no longer keep up with the traffic, while the HashSet version stays under 1%.

Open Task Manager (Windows) or Activity Monitor (Mac) beside the terminal to watch the java process rise and fall.

## Live N+1 demo: `LiveNPlusOneDemo.java`

Loads one page of 100 orders and prints every SQL statement as it is sent, like Hibernate's SQL log. The BEFORE version scrolls a wall of 101 queries; the AFTER version prints a single join.

```
java src/LiveNPlusOneDemo.java            # 100 orders, 10 ms per simulated query
java src/LiveNPlusOneDemo.java 200 5      # 200 orders, 5 ms per query
```

## Live caching demo: `LiveCachingDemo.java`

A popular product is requested 50 times per second. Every second a bar shows how many requests reached the database. Without a cache the bar is full; with a cache it drops to almost nothing, with one refresh each time the cache expires.

```
java src/LiveCachingDemo.java             # 50 req/s, 10 s per phase, 5 s cache expiry
java src/LiveCachingDemo.java 100 8 3     # 100 req/s, 8 s per phase, 3 s expiry
```

Sample output:

```
BEFORE (no cache)   1s  DB [########################################]  50   cache hits   0
AFTER  (cache)      1s  DB [#.......................................]   1   cache hits  49  <- first request loads the cache
AFTER  (cache)      2s  DB [........................................]   0   cache hits  50
AFTER  (cache)      4s  DB [#.......................................]   1   cache hits  49  <- cache expired, refreshed once
```

The short expiry is only so the refresh is visible in a talk. In production use something like 10 minutes.

## Measuring energy, not just time

These demos report CPU time, query counts and response time. To estimate energy use per method on your own application, try:

- **Java Flight Recorder**, built into the JDK: `java -XX:StartFlightRecording=duration=30s,filename=rec.jfr ...`
- **async-profiler** for low-overhead flame graphs
- **JoularJX**, an open-source Java agent that estimates energy per method

## Key takeaways

1. Performance work and sustainability work are mostly the same work.
2. Measure first. Free tools can show CPU time and even energy.
3. A few design fixes usually deliver most of the savings, in any language.

Your numbers will differ by machine. The pattern will not.
