// Run:  java Lesson02Oop.java
// Object-oriented programming the way it is used in real services today:
// interfaces + composition + records + sealed types. Deep inheritance trees are rare.

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class Lesson02Oop {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    // ---- 1. Encapsulation: private state, public behaviour that protects invariants ----
    static class BankAccount {
        private BigDecimal balance = BigDecimal.ZERO;   // nobody outside can set it directly

        void deposit(BigDecimal amount) {
            if (amount.signum() <= 0) throw new IllegalArgumentException("deposit must be positive");
            balance = balance.add(amount);
        }

        void withdraw(BigDecimal amount) {
            if (amount.compareTo(balance) > 0) throw new IllegalStateException("insufficient funds");
            balance = balance.subtract(amount);
        }

        BigDecimal balance() { return balance; }
    }

    // ---- 2. Interface = a contract. Many implementations, one way to call them ----
    interface Notifier {
        String send(String to, String message);

        // default method: shared behaviour in an interface
        default String sendAll(List<String> to, String message) {
            return String.join(";", to.stream().map(t -> send(t, message)).toList());
        }
    }

    static class EmailNotifier implements Notifier {
        public String send(String to, String message) { return "email:" + to; }
    }

    static class SmsNotifier implements Notifier {
        public String send(String to, String message) { return "sms:" + to; }
    }

    // ---- 3. Abstract class: share code + force subclasses to fill in a step ----
    abstract static class Report {
        final String render() { return header() + body(); }   // "template method" pattern
        String header() { return "# "; }
        abstract String body();
    }

    static class SalesReport extends Report {
        @Override String body() { return "sales"; }
    }

    // ---- 4. Composition over inheritance: HAS-A instead of IS-A ----
    static class OrderService {
        private final Notifier notifier;   // injected: swap email for sms without changing this class
        OrderService(Notifier notifier) { this.notifier = notifier; }
        String placeOrder(String customer) { return notifier.send(customer, "order placed"); }
    }

    // ---- 5. equals/hashCode contract: required for HashSet/HashMap keys ----
    static class Sku {
        private final String code;
        Sku(String code) { this.code = code; }
        @Override public boolean equals(Object o) {
            return o instanceof Sku other && code.equals(other.code);   // pattern matching instanceof
        }
        @Override public int hashCode() { return Objects.hash(code); }
    }

    static class BrokenSku {   // equals WITHOUT hashCode: classic bug
        private final String code;
        BrokenSku(String code) { this.code = code; }
        @Override public boolean equals(Object o) { return o instanceof BrokenSku b && code.equals(b.code); }
    }

    // ---- 6. Records: immutable data with equals/hashCode/toString generated ----
    record Money(BigDecimal amount, String currency) {
        Money {   // compact constructor = validation
            Objects.requireNonNull(amount);
            if (currency.length() != 3) throw new IllegalArgumentException("ISO currency code");
        }
        Money plus(Money other) {
            if (!currency.equals(other.currency)) throw new IllegalArgumentException("currency mismatch");
            return new Money(amount.add(other.amount), currency);   // returns NEW object
        }
    }

    // ---- 7. Sealed interface + pattern matching: the compiler knows ALL cases ----
    sealed interface PaymentResult permits Approved, Declined, Pending { }
    record Approved(String authCode) implements PaymentResult { }
    record Declined(String reason) implements PaymentResult { }
    record Pending() implements PaymentResult { }

    static String describe(PaymentResult r) {
        return switch (r) {   // no default needed: if you add a new type, this stops compiling
            case Approved a -> "approved " + a.authCode();
            case Declined(String reason) -> "declined: " + reason;   // record deconstruction
            case Pending p -> "pending";
        };
    }

    // ---- 8. Enum with fields and behaviour ----
    enum Tier {
        GOLD(new BigDecimal("0.10")), SILVER(new BigDecimal("0.05")), NONE(BigDecimal.ZERO);
        private final BigDecimal discount;
        Tier(BigDecimal d) { this.discount = d; }
        BigDecimal apply(BigDecimal price) { return price.subtract(price.multiply(discount)); }
    }

    public static void main(String[] args) {
        var acct = new BankAccount();
        acct.deposit(new BigDecimal("100"));
        acct.withdraw(new BigDecimal("30"));
        check(acct.balance().compareTo(new BigDecimal("70")) == 0, "encapsulation keeps balance valid");
        try { acct.withdraw(new BigDecimal("1000")); check(false, "should throw"); }
        catch (IllegalStateException e) { check(true, "invariant enforced: cannot overdraw"); }

        Notifier n = new SmsNotifier();   // program to the INTERFACE type
        check(n.sendAll(List.of("a", "b"), "hi").equals("sms:a;sms:b"), "polymorphism + default method");
        check(new OrderService(new EmailNotifier()).placeOrder("bob").equals("email:bob"), "composition / DI");
        check(new SalesReport().render().equals("# sales"), "template method via abstract class");

        Set<Sku> good = new HashSet<>(List.of(new Sku("A"), new Sku("A")));
        check(good.size() == 1, "equals+hashCode => set de-duplicates");
        Set<BrokenSku> bad = new HashSet<>(List.of(new BrokenSku("A"), new BrokenSku("A")));
        check(bad.size() == 2, "missing hashCode => 'duplicates' in a HashSet (bug!)");

        var m = new Money(new BigDecimal("1.50"), "USD").plus(new Money(new BigDecimal("2.00"), "USD"));
        check(m.equals(new Money(new BigDecimal("3.50"), "USD")), "records get equals for free");
        check(m.toString().contains("3.50"), "records get toString for free");

        check(describe(new Declined("no funds")).equals("declined: no funds"), "sealed types + switch patterns");
        check(Tier.GOLD.apply(new BigDecimal("100")).compareTo(new BigDecimal("90")) == 0, "enum behaviour");

        System.out.println("ALL CHECKS PASSED");
    }
}
