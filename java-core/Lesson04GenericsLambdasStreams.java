// Run:  java Lesson04GenericsLambdasStreams.java
// Generics = type-safe containers. Lambdas = functions as values. Streams = declarative data pipelines.
// You will read stream code every day in Spring codebases.

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class Lesson04GenericsLambdasStreams {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    // ---- Generics ----
    record Pair<A, B>(A first, B second) { }

    // Bounded type: T must be Comparable to itself, so we can compare
    static <T extends Comparable<T>> T maxOf(List<T> items) {
        T best = items.getFirst();
        for (T item : items) if (item.compareTo(best) > 0) best = item;
        return best;
    }

    // Wildcard "? extends Number": accept List<Integer>, List<Double>, ... (read-only use)
    static double total(List<? extends Number> nums) {
        return nums.stream().mapToDouble(Number::doubleValue).sum();
    }

    // Generic Result type: a common way to return success OR error without exceptions
    sealed interface Result<T> permits Ok, Err { }
    record Ok<T>(T value) implements Result<T> { }
    record Err<T>(String error) implements Result<T> { }

    static Result<Integer> parse(String s) {
        try { return new Ok<>(Integer.parseInt(s)); }
        catch (NumberFormatException e) { return new Err<>("not a number: " + s); }
    }

    record Txn(String account, String type, BigDecimal amount) { }

    public static void main(String[] args) {
        var p = new Pair<>("sku", 3);
        check(p.first().equals("sku") && p.second() == 3, "generic record Pair<String,Integer>");
        check(maxOf(List.of(3, 9, 4)) == 9 && maxOf(List.of("b", "z", "a")).equals("z"), "bounded generic method");
        check(total(List.of(1, 2.5)) == 3.5, "wildcard ? extends Number");
        check(parse("x") instanceof Err<Integer> e && e.error().contains("x"), "Result type instead of exceptions");

        // ---- The 5 functional interfaces you must know ----
        Function<String, Integer> length = String::length;            // T -> R  (method reference)
        Predicate<Integer> isEven = n -> n % 2 == 0;                  // T -> boolean
        Supplier<List<String>> newList = ArrayList::new;              // () -> T
        List<String> sink = new ArrayList<>();
        Consumer<String> collect = sink::add;                         // T -> void
        BiFunction<Integer, Integer, Integer> add = Integer::sum;     // (T,U) -> R
        collect.accept("x");
        check(length.apply("four") == 4 && isEven.test(4) && newList.get().isEmpty()
                && sink.size() == 1 && add.apply(2, 3) == 5, "Function/Predicate/Supplier/Consumer/BiFunction");
        check(length.andThen(n -> n * 10).apply("ab") == 20, "compose functions with andThen");
        check(isEven.negate().test(3), "combine predicates");

        // ---- Streams: source -> intermediate ops (lazy) -> terminal op ----
        List<Txn> txns = List.of(
                new Txn("A1", "DEBIT", new BigDecimal("50.00")),
                new Txn("A1", "CREDIT", new BigDecimal("200.00")),
                new Txn("B7", "DEBIT", new BigDecimal("20.00")),
                new Txn("B7", "DEBIT", new BigDecimal("5.50")));

        BigDecimal totalDebits = txns.stream()
                .filter(t -> t.type().equals("DEBIT"))
                .map(Txn::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        check(totalDebits.compareTo(new BigDecimal("75.50")) == 0, "filter -> map -> reduce");

        Map<String, BigDecimal> debitByAccount = txns.stream()
                .filter(t -> t.type().equals("DEBIT"))
                .collect(Collectors.groupingBy(Txn::account,
                        Collectors.reducing(BigDecimal.ZERO, Txn::amount, BigDecimal::add)));
        check(debitByAccount.get("B7").compareTo(new BigDecimal("25.50")) == 0, "groupingBy with a downstream collector");

        Map<Boolean, Long> bigVsSmall = txns.stream()
                .collect(Collectors.partitioningBy(t -> t.amount().compareTo(new BigDecimal("30")) > 0,
                        Collectors.counting()));
        check(bigVsSmall.get(true) == 2, "partitioningBy splits into true/false");

        String accounts = txns.stream().map(Txn::account).distinct().sorted().collect(Collectors.joining(","));
        check(accounts.equals("A1,B7"), "distinct + sorted + joining");

        check(IntStream.rangeClosed(1, 5).map(i -> i * i).sum() == 55, "IntStream avoids boxing");
        check(List.of(List.of(1, 2), List.of(3)).stream().flatMap(List::stream).count() == 3, "flatMap flattens");

        // ---- Optional: "maybe a value". Never call .get() blindly ----
        Optional<Txn> big = txns.stream().filter(t -> t.amount().compareTo(new BigDecimal("1000")) > 0).findFirst();
        check(big.isEmpty(), "findFirst returns Optional");
        String acct = big.map(Txn::account).orElse("none");
        check(acct.equals("none"), "Optional.map + orElse instead of null checks");

        System.out.println("ALL CHECKS PASSED");
    }
}
