# Lab 2: Core Java

Branch: `feat/lab2-java-core`. Commit your exercise solutions as you go; open the PR at the end.

Java 11+ can run a single source file directly (`java File.java`), so you learn the language first and Maven later. Each lesson prints `ok` lines and ends with `ALL CHECKS PASSED`.

## How to work each lesson (this method matters more than the content)

1. **Read** the file top to bottom. Every block has a comment saying what it shows and why.
2. **Predict** the output of each `check(...)`, then run `java LessonNN....java`.
3. **Break** one check on purpose; read the failure.
4. **Rewrite** one section from memory in a scratch file.
5. Do the exercises below and commit them under `java-core/exercises/`.

| Lesson | Key ideas | Real-world tie-in (where you'll see it in order-service) |
|---|---|---|
| 01 Basics | types, `BigDecimal`, overflow, `==` vs `equals`, switch expressions, text blocks, pass-by-value | money is `BigDecimal` in `Order`; text blocks hold JSON in tests |
| 02 OOP | encapsulation, interface vs abstract class, composition, `equals/hashCode`, records, sealed types, enums with behaviour | `Order` hides its state; `OrderStatus` is a state machine enum; DTOs are records |
| 03 Collections | which collection when, `merge`/`computeIfAbsent`, comparators, `ConcurrentModificationException` | `Collections.unmodifiableList` in `Order.getLines()` |
| 04 Generics, lambdas, streams | bounded generics, the 5 functional interfaces, `groupingBy`, `Optional` | `reservation.lines().stream().map(...).toList()`, `Optional.orElseThrow` |
| 05 Exceptions, IO, time | checked vs unchecked, wrapping with cause, try-with-resources, `java.nio.file`, `java.time` & DST | domain exceptions mapped to HTTP codes; `Instant` for timestamps |
| 06 Concurrency | race conditions (you'll SEE lost updates), atomics, locks, `ConcurrentHashMap`, virtual threads, `CompletableFuture`, timeouts | `spring.threads.virtual.enabled=true`; why the DB, not Java locks, protects stock |
| 07 Design patterns | Strategy, Factory, Builder, Singleton, Observer, Decorator, Adapter, Retry | `HttpInventoryClient` is an Adapter; `@Transactional` is a Decorator via proxy |

## The 12 ideas that matter most for a Spring job

1. **Program to interfaces**, inject implementations through constructors.
2. **Immutability by default**: records, `final` fields, `List.of`. Mutable shared state is where bugs live.
3. **`equals`/`hashCode` together**, always (Lesson 02 shows the HashSet bug).
4. **Never `double` for money.**
5. **Unchecked exceptions** for business errors, translated to HTTP in ONE place.
6. **Always close resources** (try-with-resources).
7. **Streams for transformations**, plain loops when there's complex control flow. Readability wins.
8. **`Optional` as a return type**, never as a field or parameter.
9. **Store `Instant` (UTC)**, convert to a zone only for display.
10. **Every remote wait has a timeout.**
11. **A Java lock protects one JVM.** With 3 pods you need the database (or a distributed lock).
12. **Composition over inheritance.**

## Exercises (commit each)

1. Lesson 02: add a `Refunded(BigDecimal amount)` record to the sealed `PaymentResult`. Notice the compiler forces you to update `describe()`. That's why sealed types exist.
2. Lesson 03: implement an LRU cache in 10 lines with `LinkedHashMap` (hint: constructor flag `accessOrder=true` and override `removeEldestEntry`). Write checks.
3. Lesson 04: from a `List<Txn>`, compute the top 2 accounts by total debit as a `List<String>` with one stream.
4. Lesson 06: rewrite the unsafe counter using `LongAdder` and explain when it beats `AtomicLong` (hint: high contention).
5. Lesson 07: implement a **circuit breaker**: after 3 consecutive failures, fail fast for 1 second without calling the supplier, then try again. Write checks with a fake clock (`Supplier<Instant>`).

## Explain it out loud
- What happens in memory when you pass a `List` to a method and the method adds to it?
- Why does a `record` make a good DTO but a poor JPA entity? (Hint: JPA needs a no-arg constructor and mutable fields; Lesson 02 + `Order.java`.)
- `synchronized` vs `AtomicInteger` vs a database row lock: when is each the right tool?
- What does `CompletableFuture.get()` without a timeout risk in a web server?
