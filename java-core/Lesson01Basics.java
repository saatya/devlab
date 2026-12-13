// Run:  java Lesson01Basics.java      (Java 21+; no build tool needed for single files)
// Each lesson prints what it does and CHECKS itself. "ALL CHECKS PASSED" = you're good.
// Exercise: after reading, change a value and watch a check fail. Then fix it.

public class Lesson01Basics {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    public static void main(String[] args) {
        System.out.println("== 1. Primitive types vs objects ==");
        int count = 42;              // 32-bit whole number
        long big = 9_000_000_000L;   // 64-bit; underscores are just for readability
        double ratio = 0.1 + 0.2;    // binary floating point: NOT exact
        boolean ready = true;
        char grade = 'A';
        check(ratio != 0.3, "0.1 + 0.2 is not exactly 0.3 in double (use BigDecimal for money)");
        check(new java.math.BigDecimal("0.1").add(new java.math.BigDecimal("0.2"))
                .compareTo(new java.math.BigDecimal("0.3")) == 0, "BigDecimal is exact");
        check(Integer.MAX_VALUE + 1 == Integer.MIN_VALUE, "int overflow wraps around silently");
        check(Math.addExact(1, 2) == 3, "Math.addExact throws on overflow instead");
        check(big > count && ready && grade == 'A', "comparisons and logical AND");

        System.out.println("== 2. var: type inference (still statically typed) ==");
        var names = new java.util.ArrayList<String>(); // compiler knows it's ArrayList<String>
        names.add("java");
        check(names.get(0).length() == 4, "var keeps full type safety");

        System.out.println("== 3. Strings are immutable ==");
        String s = "hello";
        String upper = s.toUpperCase();
        check(s.equals("hello") && upper.equals("HELLO"), "toUpperCase returns a NEW string");
        check(!new String("a").equals(null), "equals() compares content");
        String a = new String("x"), b = new String("x");
        check(a != b && a.equals(b), "== compares references, equals() compares values: ALWAYS use equals for strings");
        var sb = new StringBuilder();  // mutable: use it when building strings in loops
        for (int i = 0; i < 3; i++) sb.append(i).append(',');
        check(sb.toString().equals("0,1,2,"), "StringBuilder for loops");
        String formatted = "%s has %d items".formatted("cart", 3);
        check(formatted.equals("cart has 3 items"), "String.formatted");
        String json = """
                {"name": "lab"}
                """;   // text block (Java 15+): multi-line strings without escaping
        check(json.strip().startsWith("{"), "text blocks");

        System.out.println("== 4. Control flow ==");
        int sum = 0;
        for (int i = 1; i <= 10; i++) {
            if (i % 2 == 0) continue;   // skip evens
            sum += i;
        }
        check(sum == 25, "for loop with continue: 1+3+5+7+9");
        int n = 0;
        while (n < 5) n++;
        check(n == 5, "while loop");

        System.out.println("== 5. Switch expressions (modern Java) ==");
        String day = "SAT";
        String kind = switch (day) {
            case "SAT", "SUN" -> "weekend";
            case "MON", "TUE", "WED", "THU", "FRI" -> "weekday";
            default -> throw new IllegalArgumentException("bad day " + day);
        };
        check(kind.equals("weekend"), "switch returns a value, no fall-through bugs");

        System.out.println("== 6. Methods, overloading, pass-by-value ==");
        check(area(2) == 4 && area(2, 3) == 6, "overloading: same name, different parameters");
        int x = 1;
        bump(x);
        check(x == 1, "Java passes a COPY of primitives");
        int[] arr = {1};
        bumpArray(arr);
        check(arr[0] == 2, "...and a copy of the REFERENCE for objects (so the object can change)");

        System.out.println("== 7. Arrays ==");
        int[] scores = {70, 85, 92};
        check(scores.length == 3 && java.util.Arrays.stream(scores).max().getAsInt() == 92, "arrays have fixed length");

        System.out.println("ALL CHECKS PASSED");
    }

    static int area(int side) { return side * side; }
    static int area(int w, int h) { return w * h; }
    static void bump(int v) { v++; }
    static void bumpArray(int[] v) { v[0]++; }
}
