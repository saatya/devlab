# Lab 6: Spring Boot order-service

Branch: `feat/lab6-order`. Java 21, Spring Boot 4.1 (Spring Framework 7, Jakarta EE 11, Hibernate 7, Jackson 3).

## Step 0: build it (and be ready to fix it)

This service was written and reviewed against Spring Boot 4.1 documentation, but it **could not be compiled where it was authored** (no access to Maven Central). So your first job is the same as on day one of any real job: make the build green.

```bash
cd order-service
mvn -N wrapper:wrapper      # one time: adds ./mvnw so everyone (and CI) uses the same Maven
./mvnw -B verify -DskipITs  # compile, unit + slice tests, coverage gate
./mvnw -B verify            # also integration tests: needs Docker running (Testcontainers)
```

The places I'd look first if something fails, in order of risk: (1) test-annotation packages, which moved in Boot 4 (`@WebMvcTest`, `@AutoConfigureMockMvc` are now under `org.springframework.boot.webmvc.test.autoconfigure`); (2) Testcontainers 2.x class/artifact names; (3) `HttpInventoryClientTest` parsing `"unit_price":"1.50"` (a JSON *string*) into `BigDecimal`, which depends on Jackson 3's string-to-number coercion defaults. If (3) fails, either configure coercion or make inventory-service emit numbers; deciding which side should change is a real API-contract discussion.

If it fails, read the **first** error, not the last. Typical causes on a fresh Boot release: a class moved package (search "Spring Boot 4 migration guide <ClassName>"), or a dependency renamed. Fix it in a PR titled `fix(order): build on Spring Boot 4.1.x`. That PR is a legitimate portfolio item.

## Run it

```bash
docker compose up -d postgres                  # from repo root (Lab 4)
cd inventory-service && uvicorn app.main:create_app --factory --port 8000 &   # with INVENTORY_DATABASE_URL set
cd order-service && ./mvnw spring-boot:run     # uses jdbc:postgresql://localhost:5432/orders?user=orders
```

```bash
curl -s -X POST localhost:8000/api/v1/products -H 'content-type: application/json' \
  -d '{"sku":"APL-1","name":"Apple","unit_price":"1.50","stock":10}'
curl -si -X POST localhost:8080/api/v1/orders -H 'content-type: application/json' \
  -H 'Idempotency-Key: my-first-order-1' \
  -d '{"customerId":"c1","items":[{"sku":"APL-1","quantity":2}]}'
# run the SAME command again: 200 instead of 201, same order id. That's idempotency.
curl -s localhost:8080/actuator/health | jq
curl -s localhost:8080/actuator/prometheus | grep orders_placed
```

## How Spring works (the 10 minutes that make everything else make sense)

1. **Component scan**: at startup Spring finds classes annotated `@Component`, `@Service`, `@Repository`, `@RestController`, `@Configuration`.
2. **Beans**: it creates one instance (singleton) of each and calls constructors with the other beans they need. That's **dependency injection**. You never write `new OrderService(...)` in app code.
3. **Auto-configuration**: starters on the classpath trigger configuration. `spring-boot-starter-data-jpa` + the Postgres driver + `spring.datasource.url` → a `DataSource`, connection pool (HikariCP), `EntityManager`, `TransactionManager`, all built for you.
4. **Proxies**: annotations like `@Transactional` work by wrapping your bean in a generated proxy. Calls coming *through the proxy* get the behaviour; a method calling another method on `this` does NOT. (See the comment in `OrderService`: that's why it uses `TransactionTemplate`.)
5. **Configuration**: `application.yaml` + env vars (`SPRING_DATASOURCE_URL` overrides `spring.datasource.url`) + `@ConfigurationProperties` records for type-safe settings.

## Request lifecycle: `POST /api/v1/orders`

```
DispatcherServlet
 → OrderController.create()        @Valid runs Bean Validation on the record; bad input → 400 problem+json
 → OrderService.placeOrder()
     1. findByIdempotencyKey        replay? return existing (200)
     2. inventory.reserve(...)      HTTP to Python, NO DB transaction open (timeouts: 2s connect, 3s read)
     3. tx.execute(save order)      short transaction; prices come from inventory, never from the client
     4. on failure → release        compensation (a tiny "saga")
 → ApiExceptionHandler              maps exceptions → 404/409/503 ProblemDetail
```

### Why NO transaction around the HTTP call?
A transaction holds a DB connection. If inventory takes 3 s and 10 users order at once, 10 connections sit idle. Pool size 10 → every other request in the service now waits → outage caused by a *different* service being slow. Keep transactions short and never wrap network calls in them.

### Why compensation instead of a distributed transaction?
Two databases owned by two services can't share one ACID transaction (2PC exists, but it's fragile and slow). The industry pattern is a **saga**: each step has an undo. Here: reserve → save; if save fails → release. The honest gap: if the pod crashes between reserve and save, the reservation stays until a cleanup job releases it (Lab 5 exercise 2). Production systems often use an **outbox table** + message broker for this; it's a great interview topic.

## Class-by-class

| Class | Pattern / reason |
|---|---|
| `OrderServiceApplication` | entry point; `@ConfigurationPropertiesScan` finds `InventoryProperties` |
| `InventoryProperties` (record) | type-safe config, validated at startup (missing URL = app refuses to start) |
| `HttpClientConfig` | builds a `RestClient` with JDK `HttpClient` + explicit timeouts |
| `Order` (entity) | aggregate root; no setters; factory method `confirmed(...)`; `@Version` optimistic locking; `BigDecimal` money; lines cascade |
| `OrderLine` | `@ManyToOne(LAZY)`; package-private `attachTo` keeps both sides in sync |
| `OrderStatus` | state machine in an enum, exhaustive `switch` |
| `OrderRepository` | Spring Data derives queries from method names; `@EntityGraph` avoids N+1 |
| `InventoryClient` / `HttpInventoryClient` | port & adapter: service depends on an interface; HTTP details isolated; snake_case ↔ camelCase mapping only at the boundary |
| `OrderService` | use cases, idempotency, transaction boundary, compensation, metrics |
| `OrderController` | thin HTTP layer; DTO records with Bean Validation; 201 + `Location` vs 200 replay; own `PageResponse` |
| `ApiExceptionHandler` | `@RestControllerAdvice` → RFC 9457 `ProblemDetail` |

### Annotation cheat sheet
`@SpringBootApplication` `@Configuration` `@Bean` `@Component` `@Service` `@Repository` `@RestController` `@RequestMapping/@GetMapping/@PostMapping` `@PathVariable` `@RequestParam` `@RequestHeader` `@RequestBody` `@Valid` `@Validated` `@ConfigurationProperties` `@Entity` `@Table` `@Id` `@GeneratedValue` `@Column` `@Version` `@OneToMany/@ManyToOne` `@Enumerated` `@Transactional` `@RestControllerAdvice` `@ExceptionHandler`. Tests: `@Test` `@ParameterizedTest` `@ExtendWith(MockitoExtension.class)` `@Mock` `@WebMvcTest` `@MockitoBean` `@SpringBootTest` `@AutoConfigureMockMvc` `@Testcontainers` `@Container` `@ServiceConnection`.

## Configuration choices (application.yaml) and why

- `open-in-view: false`: otherwise Hibernate keeps a session open while rendering JSON and lazy-loads silently, hiding N+1 bugs.
- `ddl-auto: validate`: Flyway owns the schema; Hibernate only checks the entities match it. **Never `update` in production.**
- `spring.threads.virtual.enabled: true`: each request on a virtual thread; blocking I/O becomes cheap.
- `server.shutdown: graceful`: on SIGTERM finish in-flight requests (Kubernetes rolling updates depend on it).
- `management.endpoint.health.probes.enabled`: `/actuator/health/liveness` and `/readiness` for Kubernetes.
- `logging.structured.format.console: ecs`: JSON logs.

## The testing pyramid in this service

| Test | Type | Speed | What it proves |
|---|---|---|---|
| `OrderTest` | plain unit | ms | domain rules, state machine (parameterized), money math |
| `OrderServiceTest` | unit + Mockito mocks | ms | orchestration: replay skips inventory, failed save triggers release |
| `HttpInventoryClientTest` | adapter vs `MockRestServiceServer` | ms | the **wire contract** with Python: snake_case, header, status mapping |
| `OrderControllerTest` | `@WebMvcTest` slice | ~1 s | JSON, validation, status codes, exception mapping |
| `OrderFlowIT` | full app + real Postgres (Testcontainers) | ~10 s | Flyway + JPA + HTTP end-to-end, actuator endpoints |

Coverage gate: JaCoCo fails the build below 60% line coverage. Raise it to 80% as an exercise. Coverage shows what was *executed*, not what was *checked*; assertions are what count.

## Exercises (one PR each)
1. `POST /api/v1/orders/{id}/ship` using `Order.ship()`. Controller test for 200 and 409; IT for the full flow.
2. **Retry** `inventory.release()` up to 3 times with backoff (write it yourself, like Lesson 07, then compare with Spring Framework 7's built-in `@Retryable` resilience support; read the docs, don't guess).
3. Replace the `orders.placed` counter with a `Timer` around `placeOrder` and find it at `/actuator/prometheus`.
4. Add a `GET /api/v1/orders/{id}` ETag + `If-None-Match` → 304 using the `version` field.
5. Write a **contract test**: a JSON file `contracts/reserve-response.json` used by BOTH `HttpInventoryClientTest` (Java parses it) and a pytest that checks inventory-service produces that shape. This catches cross-language breaking changes.

## Explain it out loud
- What is a Spring bean and who creates it?
- Why does `@Transactional` on a private method or a self-call do nothing?
- `@WebMvcTest` vs `@SpringBootTest`: what's loaded, and when do you use each?
- Optimistic locking: what happens when two people cancel the same order at the same moment?
