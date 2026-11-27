import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.Path2D;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.Function;

/**
 * Visual dashboard for the talk "Efficient Backend Design Is Green Design".
 *
 * One window, three tabs, live charts. Pure Java (Swing), nothing to install.
 *
 *   Tab 1  Data structure : live CPU chart, ArrayList vs HashSet under the same traffic
 *   Tab 2  N+1 queries    : live query counter and SQL log, lazy loading vs join fetch
 *   Tab 3  Caching        : live database-load bars per second, no cache vs cache
 *
 * In each tab, press "Run BEFORE", explain, then press "Run AFTER".
 *
 * Run (Java 21+):   java src/GreenDemoDashboard.java
 *
 * Optional, for rehearsal or as a backup on stage:
 *   java -Ddemo.tab=2 -Ddemo.autorun=true src/GreenDemoDashboard.java
 *   opens tab 2 and runs BEFORE then AFTER automatically.
 */
public class GreenDemoDashboard {

    // ---------- colours (match the slide deck) ----------
    static final Color DARK = new Color(0x14352A);
    static final Color GREEN = new Color(0x2E7D4F);
    static final Color LIGHT_GREEN = new Color(0x8BC34A);
    static final Color RED = new Color(0xC0392B);
    static final Color PANEL_BG = new Color(0xF4F8F1);
    static final Color GRID = new Color(0xD9E3D4);
    static final Color MUTED = new Color(0x5B6B63);

    static final Font TITLE = new Font(Font.SANS_SERIF, Font.BOLD, 26);
    static final Font TEXT = new Font(Font.SANS_SERIF, Font.PLAIN, 18);
    static final Font BOLD = new Font(Font.SANS_SERIF, Font.BOLD, 18);
    static final Font SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 15);
    static final Font BIG = new Font(Font.SANS_SERIF, Font.BOLD, 40);
    static final Font MONO = new Font(Font.MONOSPACED, Font.PLAIN, 15);

    public static void main(String[] args) {
        SwingUtilities.invokeLater(GreenDemoDashboard::start);
    }

    static void start() {
        JFrame frame = new JFrame("Efficient Backend Design Is Green Design");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(DARK);
        header.setBorder(new EmptyBorder(14, 24, 14, 24));
        JLabel title = new JLabel("Efficient Backend Design Is Green Design");
        title.setFont(TITLE);
        title.setForeground(Color.WHITE);
        JLabel subtitle = new JLabel("Same traffic, same answers, different design");
        subtitle.setFont(TEXT);
        subtitle.setForeground(LIGHT_GREEN);
        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.SOUTH);
        root.add(header, BorderLayout.NORTH);

        CpuTab cpuTab = new CpuTab();
        NPlusOneTab nPlusOneTab = new NPlusOneTab();
        CachingTab cachingTab = new CachingTab();

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(BOLD);
        tabs.addTab("1. Data structure", cpuTab);
        tabs.addTab("2. N+1 queries", nPlusOneTab);
        tabs.addTab("3. Caching", cachingTab);
        root.add(tabs, BorderLayout.CENTER);

        frame.setContentPane(root);
        frame.setSize(1280, 800);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        // repaint all charts 10 times a second while demos run
        new javax.swing.Timer(100, e -> tabs.getSelectedComponent().repaint()).start();

        int tab = Integer.getInteger("demo.tab", 1);
        tabs.setSelectedIndex(Math.max(0, Math.min(2, tab - 1)));
        if (Boolean.getBoolean("demo.autorun")) {
            DemoTab selected = (DemoTab) tabs.getSelectedComponent();
            selected.autoRun();
        }
    }

    // =====================================================================
    // Shared tab layout: explanation, buttons, chart area, stat cards
    // =====================================================================

    abstract static class DemoTab extends JPanel {
        final JButton beforeButton = button("Run BEFORE", RED);
        final JButton afterButton = button("Run AFTER", GREEN);
        final JButton resetButton = button("Reset", MUTED);
        final StatCard beforeCard = new StatCard("BEFORE", RED);
        final StatCard afterCard = new StatCard("AFTER", GREEN);
        volatile boolean running = false;

        DemoTab(String explanation, String beforeLabel, String afterLabel) {
            super(new BorderLayout(0, 12));
            setBackground(Color.WHITE);
            setBorder(new EmptyBorder(16, 24, 16, 24));

            JPanel top = new JPanel(new BorderLayout(0, 10));
            top.setOpaque(false);
            JLabel text = new JLabel(explanation);
            text.setFont(TEXT);
            text.setForeground(DARK);
            top.add(text, BorderLayout.NORTH);

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            buttons.setOpaque(false);
            beforeButton.setText("Run BEFORE: " + beforeLabel);
            afterButton.setText("Run AFTER: " + afterLabel);
            buttons.add(beforeButton);
            buttons.add(Box.createHorizontalStrut(12));
            buttons.add(afterButton);
            buttons.add(Box.createHorizontalStrut(12));
            buttons.add(resetButton);
            top.add(buttons, BorderLayout.CENTER);
            JComponent extra = extraControls();
            if (extra != null) top.add(extra, BorderLayout.SOUTH);
            add(top, BorderLayout.NORTH);

            JPanel cards = new JPanel(new GridLayout(2, 1, 0, 12));
            cards.setOpaque(false);
            cards.setPreferredSize(new Dimension(290, 0));
            cards.add(beforeCard);
            cards.add(afterCard);
            add(cards, BorderLayout.EAST);

            beforeButton.addActionListener(e -> runInBackground(true));
            afterButton.addActionListener(e -> runInBackground(false));
            resetButton.addActionListener(e -> { if (!running) { reset(); repaint(); } });
        }

        JComponent extraControls() { return null; }

        abstract void runDemo(boolean before) throws Exception;

        abstract void reset();

        void runInBackground(boolean before) {
            if (running) return;
            running = true;
            setButtonsEnabled(false);
            Thread worker = new Thread(() -> {
                try {
                    runDemo(before);
                } catch (Exception ex) {
                    ex.printStackTrace();
                } finally {
                    running = false;
                    SwingUtilities.invokeLater(() -> { setButtonsEnabled(true); repaint(); });
                }
            }, "demo-worker");
            worker.setDaemon(true);
            worker.start();
        }

        /** Runs BEFORE, waits, then AFTER. Used by -Ddemo.autorun=true. */
        void autoRun() {
            Thread t = new Thread(() -> {
                try {
                    Thread.sleep(1500);
                    while (running) Thread.sleep(100);   // wait for any warm-up to finish
                    SwingUtilities.invokeAndWait(() -> runInBackground(true));
                    while (running) Thread.sleep(100);
                    Thread.sleep(1500);
                    SwingUtilities.invokeAndWait(() -> runInBackground(false));
                } catch (Exception ignored) { }
            });
            t.setDaemon(true);
            t.start();
        }

        void setButtonsEnabled(boolean enabled) {
            beforeButton.setEnabled(enabled);
            afterButton.setEnabled(enabled);
            resetButton.setEnabled(enabled);
        }

        static void ui(Runnable r) { SwingUtilities.invokeLater(r); }
    }

    static JButton button(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(BOLD);
        b.setForeground(Color.WHITE);
        b.setBackground(color);
        b.setOpaque(true);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(10, 18, 10, 18));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** A card with a label, one big number and a line of detail. */
    static class StatCard extends JPanel {
        private final JLabel value = new JLabel("-");
        private final JLabel detail = new JLabel(" ");

        StatCard(String title, Color color) {
            super(new BorderLayout());
            setBackground(PANEL_BG);
            setBorder(new EmptyBorder(14, 18, 14, 18));
            JLabel t = new JLabel(title);
            t.setFont(BOLD);
            t.setForeground(color);
            value.setFont(BIG);
            value.setForeground(color);
            detail.setFont(SMALL);
            detail.setForeground(MUTED);
            add(t, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
            add(detail, BorderLayout.SOUTH);
        }

        void set(String big, String small) {
            SwingUtilities.invokeLater(() -> { value.setText(big); detail.setText("<html>" + small + "</html>"); });
        }
    }

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g2;
    }

    // =====================================================================
    // Tab 1: Data structure, live CPU chart
    // =====================================================================

    static class CpuTab extends DemoTab {
        static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
        static final int BLOCKED_USERS = 20_000;
        static final int ORDERS_PER_REQUEST = 1_000;
        static final int SECONDS = 10;
        static final int SAMPLES_PER_SECOND = 2;

        final List<Long> blockedList = new ArrayList<>();
        final Set<Long> blockedSet;
        final List<Double> beforeSeries = new CopyOnWriteArrayList<>();
        final List<Double> afterSeries = new CopyOnWriteArrayList<>();
        JSlider traffic;
        JLabel trafficLabel;

        CpuTab() {
            super("Each request checks 1,000 orders against 20,000 blocked users. Only the collection type changes.",
                    "ArrayList", "HashSet");
            for (long i = 0; i < BLOCKED_USERS; i++) blockedList.add(i * 2);
            blockedSet = new HashSet<>(blockedList);
            add(new LineChart(), BorderLayout.CENTER);
            reset();
            warmUp();
        }

        /**
         * Runs both versions for a few seconds when the window opens, so the JIT compiler has
         * optimised the code before the audience sees any numbers. Without this the first
         * seconds of BEFORE look much worse than the steady state.
         */
        void warmUp() {
            running = true;
            setButtonsEnabled(false);
            beforeButton.setText("Warming up the JVM...");
            Thread t = new Thread(() -> {
                long[][] requests = buildRequests(5);
                long end = System.nanoTime() + 4_000_000_000L;
                while (System.nanoTime() < end) {
                    for (long[] r : requests) { handle(r, blockedList); handle(r, blockedSet); }
                }
                running = false;
                ui(() -> { beforeButton.setText("Run BEFORE: ArrayList"); setButtonsEnabled(true); });
            }, "jit-warm-up");
            t.setDaemon(true);
            t.start();
        }

        @Override
        JComponent extraControls() {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            p.setOpaque(false);
            trafficLabel = new JLabel();
            trafficLabel.setFont(BOLD);
            trafficLabel.setForeground(DARK);
            traffic = new JSlider(10, 100, 20);
            traffic.setOpaque(false);
            traffic.setPreferredSize(new Dimension(320, 40));
            traffic.addChangeListener(e -> trafficLabel.setText("Traffic: " + traffic.getValue() + " requests/second   "));
            trafficLabel.setText("Traffic: 20 requests/second   ");
            p.add(trafficLabel);
            p.add(traffic);
            return p;
        }

        @Override
        void reset() {
            beforeSeries.clear();
            afterSeries.clear();
            beforeCard.set("-", "Average CPU, % of one core");
            afterCard.set("-", "Average CPU, % of one core");
        }

        @Override
        void runDemo(boolean before) throws Exception {
            Collection<Long> blocked = before ? blockedList : blockedSet;
            List<Double> series = before ? beforeSeries : afterSeries;
            StatCard card = before ? beforeCard : afterCard;
            series.clear();

            int perSecond = traffic.getValue();
            int perSample = Math.max(1, perSecond / SAMPLES_PER_SECOND);
            long sampleNanos = 1_000_000_000L / SAMPLES_PER_SECOND;
            long[][] requests = buildRequests(perSample);

            for (int i = 0; i < 3; i++) handle(requests[0], blocked);   // JIT warm-up

            double total = 0;
            int handled = 0;
            int expected = 0;
            for (int s = 0; s < SECONDS * SAMPLES_PER_SECOND; s++) {
                long wallStart = System.nanoTime();
                long cpuStart = THREADS.getCurrentThreadCpuTime();
                for (long[] request : requests) {
                    handle(request, blocked);
                    handled++;
                    if (System.nanoTime() - wallStart > sampleNanos) break;   // cannot keep up
                }
                expected += requests.length;
                long cpu = THREADS.getCurrentThreadCpuTime() - cpuStart;
                long wall = System.nanoTime() - wallStart;
                if (wall < sampleNanos) Thread.sleep((sampleNanos - wall) / 1_000_000);

                double percent = Math.min(100.0, cpu * 100.0 / sampleNanos);
                series.add(percent);
                total += percent;
                double avg = total / series.size();
                String missed = handled < expected
                        ? "<br><font color='#C0392B'>Can't keep up: " + (expected - handled) + " requests late</font>"
                        : "";
                card.set(String.format("%.1f%%", avg),
                        "Average CPU, % of one core<br>Requests handled: " + handled + missed);
            }
        }

        static int handle(long[] userIds, Collection<Long> blocked) {
            int rejected = 0;
            for (long id : userIds) if (blocked.contains(id)) rejected++;
            return rejected;
        }

        static long[][] buildRequests(int count) {
            Random random = new Random(42);
            long[][] requests = new long[count][ORDERS_PER_REQUEST];
            for (long[] r : requests)
                for (int i = 0; i < r.length; i++) r[i] = random.nextInt(BLOCKED_USERS * 4);
            return requests;
        }

        /** Line chart: CPU % over time, BEFORE in red, AFTER in green. */
        class LineChart extends JComponent {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                int w = getWidth(), h = getHeight();
                int left = 80, right = 24, top = 44, bottom = 52;
                int cw = w - left - right, ch = h - top - bottom;

                g2.setColor(PANEL_BG);
                g2.fillRect(0, 0, w, h);
                g2.setFont(BOLD);
                g2.setColor(DARK);
                g2.drawString("CPU used to handle the same traffic (% of one core)", left, 28);

                g2.setFont(SMALL);
                for (int p = 0; p <= 100; p += 25) {
                    int y = top + ch - (int) (ch * p / 100.0);
                    g2.setColor(GRID);
                    g2.drawLine(left, y, left + cw, y);
                    g2.setColor(MUTED);
                    g2.drawString(p + "%", left - 50, y + 5);
                }
                for (int s = 0; s <= SECONDS; s += 2) {
                    int x = left + (int) (cw * s / (double) SECONDS);
                    g2.setColor(MUTED);
                    g2.drawString(s + "s", x - 8, top + ch + 24);
                }
                g2.drawString("time", left + cw - 30, top + ch + 44);

                drawSeries(g2, beforeSeries, RED, left, top, cw, ch);
                drawSeries(g2, afterSeries, GREEN, left, top, cw, ch);

                g2.setFont(BOLD);
                int lx = left + cw - 360;
                g2.setColor(RED);
                g2.fillRoundRect(lx, 12, 18, 18, 6, 6);
                g2.drawString("BEFORE: ArrayList", lx + 26, 28);
                g2.setColor(GREEN);
                g2.fillRoundRect(lx + 200, 12, 18, 18, 6, 6);
                g2.drawString("AFTER: HashSet", lx + 226, 28);
                g2.dispose();
            }

            void drawSeries(Graphics2D g2, List<Double> series, Color color, int left, int top, int cw, int ch) {
                if (series.isEmpty()) return;
                int total = SECONDS * SAMPLES_PER_SECOND;
                Path2D line = new Path2D.Double();
                Path2D area = new Path2D.Double();
                int baseY = top + ch;
                area.moveTo(left, baseY);
                for (int i = 0; i < series.size(); i++) {
                    double x = left + cw * (i + 1) / (double) total;
                    double y = baseY - ch * series.get(i) / 100.0;
                    if (i == 0) {
                        line.moveTo(left, y);
                        area.lineTo(left, y);
                    }
                    line.lineTo(x, y);
                    area.lineTo(x, y);
                }
                area.lineTo(left + cw * series.size() / (double) total, baseY);
                area.closePath();
                g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 45));
                g2.fill(area);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(line);
            }
        }
    }

    // =====================================================================
    // Tab 2: N+1 queries, live query counter and SQL log
    // =====================================================================

    static class NPlusOneTab extends DemoTab {
        static final int ORDERS = 100;
        static final long ROUND_TRIP_MS = 15;

        volatile int beforeQueries = 0, afterQueries = 0;
        volatile long beforeMs = -1, afterMs = -1;
        final JTextArea log = new JTextArea();

        NPlusOneTab() {
            super("Show one page of 100 orders with their customer names. Each query is one trip to the database.",
                    "lazy loading", "join fetch");

            JPanel center = new JPanel(new BorderLayout(0, 12));
            center.setOpaque(false);
            center.add(new QueryBars(), BorderLayout.NORTH);

            log.setEditable(false);
            log.setFont(MONO);
            log.setBackground(new Color(0x1E2A24));
            log.setForeground(new Color(0xE6EFE2));
            log.setBorder(new EmptyBorder(10, 12, 10, 12));
            JScrollPane scroll = new JScrollPane(log);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            center.add(scroll, BorderLayout.CENTER);
            add(center, BorderLayout.CENTER);
            reset();
        }

        @Override
        void reset() {
            beforeQueries = afterQueries = 0;
            beforeMs = afterMs = -1;
            log.setText("SQL sent to the database will appear here\n");
            beforeCard.set("-", "Queries for one page");
            afterCard.set("-", "Queries for one page");
        }

        @Override
        void runDemo(boolean before) throws Exception {
            ui(() -> log.setText(before
                    ? "-- BEFORE: orderRepo.findAll(), then o.getCustomer().getName() in a loop\n"
                    : "-- AFTER: @Query(\"select o from Order o join fetch o.customer\")\n"));
            if (before) { beforeQueries = 0; beforeMs = -1; } else { afterQueries = 0; afterMs = -1; }
            long start = System.nanoTime();

            if (before) {
                sql(true, "select o.id, o.customer_id from orders o");
                for (int i = 1; i <= ORDERS; i++) {
                    sql(true, "select c.id, c.name from customers c where c.id = " + i);
                }
                beforeMs = (System.nanoTime() - start) / 1_000_000;
                beforeCard.set(String.valueOf(beforeQueries), "Queries for one page<br>Page time: " + beforeMs + " ms");
            } else {
                sql(false, "select o.id, c.name from orders o join customers c on c.id = o.customer_id");
                afterMs = (System.nanoTime() - start) / 1_000_000;
                afterCard.set(String.valueOf(afterQueries), "Queries for one page<br>Page time: " + afterMs + " ms");
            }
            int q = before ? beforeQueries : afterQueries;
            ui(() -> log.append(String.format("%n-- %d %s for ONE page. 1,000 page views = %,d queries.%n",
                    q, q == 1 ? "query" : "queries", q * 1000)));
        }

        void sql(boolean before, String statement) throws InterruptedException {
            if (before) beforeQueries++; else afterQueries++;
            int n = before ? beforeQueries : afterQueries;
            if (before) beforeCard.set(String.valueOf(n), "Queries for one page");
            else afterCard.set(String.valueOf(n), "Queries for one page");
            ui(() -> {
                log.append("Hibernate: " + statement + "\n");
                log.setCaretPosition(log.getDocument().getLength());
            });
            Thread.sleep(ROUND_TRIP_MS);
        }

        /** Two horizontal bars that grow with every query sent. */
        class QueryBars extends JComponent {
            QueryBars() { setPreferredSize(new Dimension(0, 170)); }

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                int w = getWidth();
                g2.setColor(PANEL_BG);
                g2.fillRect(0, 0, w, getHeight());
                g2.setFont(BOLD);
                g2.setColor(DARK);
                g2.drawString("Database queries for one page", 20, 30);

                int labelW = 230, barX = 20 + labelW, barW = w - barX - 110;
                drawBar(g2, "BEFORE: lazy loading", beforeQueries, RED, 55, barX, barW, labelW);
                drawBar(g2, "AFTER: join fetch", afterQueries, GREEN, 110, barX, barW, labelW);
                g2.dispose();
            }

            void drawBar(Graphics2D g2, String label, int value, Color color, int y, int barX, int barW, int labelW) {
                g2.setFont(BOLD);
                g2.setColor(color);
                g2.drawString(label, 20, y + 27);
                g2.setColor(GRID);
                g2.fillRoundRect(barX, y, barW, 40, 10, 10);
                int filled = value == 0 ? 0 : Math.max(8, (int) (barW * value / (double) (ORDERS + 1)));
                g2.setColor(color);
                g2.fillRoundRect(barX, y, filled, 40, 10, 10);
                g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
                g2.drawString(String.valueOf(value), barX + barW + 16, y + 31);
            }
        }
    }

    // =====================================================================
    // Tab 3: Caching, live database load per second
    // =====================================================================

    static class CachingTab extends DemoTab {
        static final int REQUESTS_PER_SECOND = 50;
        static final int SECONDS = 10;
        static final int TTL_SECONDS = 5;
        static final long QUERY_MS = 2;

        final AtomicIntegerArray beforeCalls = new AtomicIntegerArray(SECONDS);
        final AtomicIntegerArray afterCalls = new AtomicIntegerArray(SECONDS);
        volatile int beforeProgress = 0, afterProgress = 0;   // seconds completed or in progress
        volatile int dbCalls = 0;

        CachingTab() {
            super("A popular product is requested 50 times every second. Cache expiry is " + TTL_SECONDS
                    + " s here so you can see it refresh.", "no cache", "cache");
            add(new LoadBars(), BorderLayout.CENTER);
            reset();
        }

        @Override
        void reset() {
            for (int i = 0; i < SECONDS; i++) { beforeCalls.set(i, 0); afterCalls.set(i, 0); }
            beforeProgress = afterProgress = 0;
            beforeCard.set("-", "Database calls in " + SECONDS + " s");
            afterCard.set("-", "Database calls in " + SECONDS + " s");
        }

        @Override
        void runDemo(boolean before) throws Exception {
            AtomicIntegerArray calls = before ? beforeCalls : afterCalls;
            for (int i = 0; i < SECONDS; i++) calls.set(i, 0);
            if (before) beforeProgress = 0; else afterProgress = 0;

            Map<Long, long[]> cacheExpiry = new HashMap<>();      // id -> {expiresAtNanos}
            Map<Long, String> cacheValues = new HashMap<>();
            Function<Long, String> getProduct = before
                    ? this::loadFromDatabase
                    : id -> {
                        long now = System.nanoTime();
                        long[] exp = cacheExpiry.get(id);
                        if (exp != null && now < exp[0]) return cacheValues.get(id);     // cache hit
                        String v = loadFromDatabase(id);                                  // miss: load once
                        cacheValues.put(id, v);
                        cacheExpiry.put(id, new long[]{now + TTL_SECONDS * 1_000_000_000L});
                        return v;
                    };

            int total = 0;
            for (int s = 0; s < SECONDS; s++) {
                if (before) beforeProgress = s + 1; else afterProgress = s + 1;
                long secondStart = System.nanoTime();
                long gap = 1_000_000_000L / REQUESTS_PER_SECOND;
                for (int r = 0; r < REQUESTS_PER_SECOND; r++) {
                    int startCalls = dbCalls;
                    getProduct.apply(42L);
                    if (dbCalls > startCalls) { calls.incrementAndGet(s); total++; }
                    long target = secondStart + (r + 1) * gap;                 // spread requests across the second
                    long sleep = (target - System.nanoTime()) / 1_000_000;
                    if (sleep > 0) Thread.sleep(sleep);
                }
                int served = (s + 1) * REQUESTS_PER_SECOND;
                (before ? beforeCard : afterCard).set(String.valueOf(total),
                        "Database calls in " + (s + 1) + " s<br>Requests served: " + served
                                + "<br>Cache hits: " + (served - total));
            }
        }

        String loadFromDatabase(long id) {
            dbCalls++;
            try { Thread.sleep(QUERY_MS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return "Product-" + id;
        }

        /** Grouped bars per second: database calls BEFORE (red) and AFTER (green). */
        class LoadBars extends JComponent {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                int w = getWidth(), h = getHeight();
                int left = 80, right = 24, top = 84, bottom = 52;
                int cw = w - left - right, ch = h - top - bottom;

                g2.setColor(PANEL_BG);
                g2.fillRect(0, 0, w, h);
                g2.setFont(BOLD);
                g2.setColor(DARK);
                g2.drawString("Requests that reached the DATABASE, per second", left, 28);

                g2.setFont(SMALL);
                for (int v = 0; v <= REQUESTS_PER_SECOND; v += 10) {
                    int y = top + ch - (int) (ch * v / (double) REQUESTS_PER_SECOND);
                    g2.setColor(GRID);
                    g2.drawLine(left, y, left + cw, y);
                    g2.setColor(MUTED);
                    g2.drawString(String.valueOf(v), left - 40, y + 5);
                }

                double group = cw / (double) SECONDS;
                int barW = (int) (group * 0.34);
                for (int s = 0; s < SECONDS; s++) {
                    int gx = left + (int) (group * s + group * 0.12);
                    if (s < beforeProgress) drawBar(g2, beforeCalls.get(s), RED, gx, top, ch, barW, false);
                    if (s < afterProgress) {
                        int v = afterCalls.get(s);
                        drawBar(g2, v, GREEN, gx + barW + 6, top, ch, barW, v > 0 && s > 0);
                    }
                    g2.setFont(SMALL);
                    g2.setColor(MUTED);
                    g2.drawString((s + 1) + "s", gx + barW - 6, top + ch + 24);
                }

                g2.setFont(BOLD);
                int lx = left + cw - 380;
                g2.setColor(RED);
                g2.fillRoundRect(lx, 12, 18, 18, 6, 6);
                g2.drawString("BEFORE: no cache", lx + 26, 28);
                g2.setColor(GREEN);
                g2.fillRoundRect(lx + 210, 12, 18, 18, 6, 6);
                g2.drawString("AFTER: cache", lx + 236, 28);
                g2.dispose();
            }

            void drawBar(Graphics2D g2, int value, Color color, int x, int top, int ch, int barW, boolean refresh) {
                int bh = value == 0 ? 0 : Math.max(4, (int) (ch * value / (double) REQUESTS_PER_SECOND));
                int y = top + ch - bh;
                g2.setColor(color);
                g2.fillRoundRect(x, y, barW, bh, 6, 6);
                g2.setFont(BOLD);
                String label = String.valueOf(value);
                int lw = g2.getFontMetrics().stringWidth(label);
                g2.drawString(label, x + (barW - lw) / 2, y - 8);
                if (refresh) {
                    g2.setFont(SMALL);
                    g2.drawString("refresh", x + (barW - g2.getFontMetrics().stringWidth("refresh")) / 2, y - 30);
                }
            }
        }
    }
}
