// Run:  java Lesson03Collections.java
// Which collection when? This table is asked in almost every Java interview:
//   ArrayList   ordered, index access O(1), the default list
//   HashMap     key->value, O(1) average lookup, NO ordering guarantee
//   LinkedHashMap  like HashMap but remembers insertion order (also LRU caches)
//   TreeMap     sorted by key, O(log n), range queries (headMap/tailMap)
//   HashSet     unique values, O(1) contains
//   ArrayDeque  stack AND queue (prefer it over Stack/LinkedList)
//   PriorityQueue  always gives you the smallest (or by Comparator) next

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;

public class Lesson03Collections {

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        System.out.println("  ok  " + what);
    }

    record Task(String name, int priority) { }

    public static void main(String[] args) {
        List<String> list = new ArrayList<>(List.of("b", "a", "c"));
        list.sort(Comparator.naturalOrder());
        check(list.equals(List.of("a", "b", "c")), "ArrayList + sort");

        List<String> fixed = List.of("x", "y");
        try { fixed.add("z"); check(false, "should throw"); }
        catch (UnsupportedOperationException e) { check(true, "List.of is IMMUTABLE (safe to share)"); }

        // Word count: the most common Map pattern
        Map<String, Integer> counts = new HashMap<>();
        for (String w : "to be or not to be".split(" ")) {
            counts.merge(w, 1, Integer::sum);   // insert 1, or add 1 to existing
        }
        check(counts.get("to") == 2 && counts.get("or") == 1, "HashMap.merge for counting");
        check(counts.getOrDefault("xyz", 0) == 0, "getOrDefault avoids null checks");

        Map<String, List<String>> byTeam = new HashMap<>();
        byTeam.computeIfAbsent("api", k -> new ArrayList<>()).add("satya");
        byTeam.computeIfAbsent("api", k -> new ArrayList<>()).add("ravi");
        check(byTeam.get("api").size() == 2, "computeIfAbsent for grouping");

        Map<String, Integer> ordered = new LinkedHashMap<>();
        ordered.put("first", 1); ordered.put("second", 2); ordered.put("third", 3);
        check(String.join(",", ordered.keySet()).equals("first,second,third"), "LinkedHashMap keeps insertion order");

        TreeMap<Integer, String> slaTiers = new TreeMap<>(Map.of(100, "gold", 500, "silver", 2000, "bronze"));
        check(slaTiers.ceilingEntry(350).getValue().equals("silver"), "TreeMap range lookup (latency 350ms -> silver)");

        Set<String> seen = new java.util.HashSet<>();
        check(seen.add("x") && !seen.add("x"), "Set.add returns false for duplicates");

        Deque<String> stack = new ArrayDeque<>();
        stack.push("a"); stack.push("b");
        check(stack.pop().equals("b"), "ArrayDeque as stack (LIFO)");
        Deque<String> queue = new ArrayDeque<>();
        queue.offer("a"); queue.offer("b");
        check(queue.poll().equals("a"), "ArrayDeque as queue (FIFO)");

        PriorityQueue<Task> pq = new PriorityQueue<>(Comparator.comparingInt(Task::priority));
        pq.add(new Task("low", 5)); pq.add(new Task("urgent", 1)); pq.add(new Task("mid", 3));
        check(pq.poll().name().equals("urgent"), "PriorityQueue returns highest priority first");

        // Comparator chaining: sort by priority, then name
        List<Task> tasks = new ArrayList<>(List.of(new Task("b", 2), new Task("a", 2), new Task("c", 1)));
        tasks.sort(Comparator.comparingInt(Task::priority).thenComparing(Task::name));
        check(tasks.get(0).name().equals("c") && tasks.get(1).name().equals("a"), "Comparator.thenComparing");

        // Classic bug: modifying a list while looping over it
        List<Integer> nums = new ArrayList<>(List.of(1, 2, 3, 4));
        try {
            for (Integer x : nums) if (x % 2 == 0) nums.remove(x);
            check(false, "should throw");
        } catch (ConcurrentModificationException e) {
            check(true, "remove inside for-each throws ConcurrentModificationException");
        }
        nums = new ArrayList<>(List.of(1, 2, 3, 4));
        nums.removeIf(x -> x % 2 == 0);   // correct way
        check(nums.equals(List.of(1, 3)), "removeIf is the safe way");
        Iterator<Integer> it = new ArrayList<>(List.of(1, 2)).iterator();
        check(it.hasNext(), "(Iterator.remove() is the other safe way)");

        System.out.println("ALL CHECKS PASSED");
    }
}
