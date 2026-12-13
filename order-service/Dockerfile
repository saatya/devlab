# ---- Stage 1: build with Maven + JDK (big image, thrown away) ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline          # cached layer: re-runs only when pom.xml changes
COPY src ./src
RUN mvn -q -B -DskipTests package             # tests already ran in Jenkins before this step
# Spring Boot "tools" jar mode splits the fat jar into dependencies + app (faster startup, better layer caching)
RUN java -Djarmode=tools -jar target/order-service-1.0.0.jar extract --destination /out

# ---- Stage 2: runtime = JRE only (no compiler, no Maven, smaller attack surface) ----
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /out/ ./
RUN useradd --uid 10001 --no-create-home appuser
USER 10001
EXPOSE 8080
# MaxRAMPercentage: size the heap from the container memory LIMIT, leaving room for non-heap memory.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "order-service-1.0.0.jar"]
