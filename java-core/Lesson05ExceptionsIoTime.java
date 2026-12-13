// Run:  java Lesson05ExceptionsIoTime.java
// Exceptions, files, dates: the "boring" parts that cause most production incidents.

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class Lesson05ExceptionsIoTime {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    // Custom exception carrying context. Unchecked (RuntimeException) is the norm in Spring apps.
    static class PaymentDeclinedException extends RuntimeException {
        final String code;
        PaymentDeclinedException(String code, String message) { super(message); this.code = code; }
    }

    // A resource that must ALWAYS be closed (files, sockets, DB connections)
    static class Connection implements AutoCloseable {
        static int open = 0;
        Connection() { open++; }
        void query(boolean fail) { if (fail) throw new IllegalStateException("query failed"); }
        @Override public void close() { open--; }
    }

    static int parsePort(String raw) {
        try {
            int port = Integer.parseInt(raw);
            if (port < 1 || port > 65535) throw new IllegalArgumentException("port out of range: " + port);
            return port;
        } catch (NumberFormatException e) {
            // WRAP with context, keep the cause: the stack trace shows both
            throw new IllegalArgumentException("invalid port '" + raw + "'", e);
        }
    }

    public static void main(String[] args) throws IOException {
        System.out.println("== Exceptions ==");
        try { parsePort("abc"); }
        catch (IllegalArgumentException e) {
            check(e.getCause() instanceof NumberFormatException, "wrapped exception keeps its cause");
        }
        try { throw new PaymentDeclinedException("51", "insufficient funds"); }
        catch (PaymentDeclinedException e) { check(e.code.equals("51"), "custom exception with data"); }

        try (var c = new Connection()) {   // try-with-resources: close() runs even on exception
            c.query(true);
        } catch (IllegalStateException e) {
            check(Connection.open == 0, "try-with-resources closed the connection despite the failure");
        }

        String result;
        try { result = "body"; }
        finally { /* finally always runs: cleanup that isn't an AutoCloseable */ }
        check(result.equals("body"), "finally block");

        // Checked exceptions (IOException) MUST be declared or handled. In lambdas, wrap them:
        try {
            List.of("x").forEach(s -> { throw new UncheckedIOException(new IOException("disk")); });
        } catch (UncheckedIOException e) { check(true, "UncheckedIOException wraps checked IO in lambdas"); }

        System.out.println("== Files (java.nio) ==");
        Path dir = Files.createTempDirectory("lab");
        Path csv = dir.resolve("orders.csv");
        Files.writeString(csv, "id,amount\n1,10.50\n2,4.25\n", StandardCharsets.UTF_8);
        List<String> lines = Files.readAllLines(csv);
        check(lines.size() == 3, "write + read small file");
        double sum;
        try (BufferedReader reader = Files.newBufferedReader(csv)) {   // stream big files line by line
            sum = reader.lines().skip(1).mapToDouble(l -> Double.parseDouble(l.split(",")[1])).sum();
        }
        check(sum == 14.75, "stream a file without loading it all");
        Files.delete(csv); Files.delete(dir);

        System.out.println("== java.time (never use java.util.Date) ==");
        Instant now = Instant.parse("2026-03-08T07:30:00Z");   // a point on the UTC timeline: store THIS
        ZonedDateTime dallas = now.atZone(ZoneId.of("America/Chicago"));
        check(dallas.getHour() == 1, "Instant -> local time in Dallas (DST day!)");
        ZonedDateTime plusDay = dallas.plusDays(1);
        check(Duration.between(dallas, plusDay).toHours() == 24 || Duration.between(dallas, plusDay).toHours() == 23,
                "calendar day vs 24h can differ around DST: be explicit");
        LocalDate due = LocalDate.of(2026, 1, 31).plusMonths(1);
        check(due.equals(LocalDate.of(2026, 2, 28)), "plusMonths clamps to month end");
        check(DateTimeFormatter.ISO_LOCAL_DATE.format(due).equals("2026-02-28"), "ISO-8601 formatting for APIs");

        System.out.println("ALL CHECKS PASSED");
    }
}
