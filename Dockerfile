# Optional. Maven (./mvnw) is the primary way to build, test and run; see README "Docker".

# ---- build: compile and package with the Maven wrapper, on Java 21 ----------------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
RUN ./mvnw -B -q dependency:go-offline
COPY src/ src/
RUN ./mvnw -B -q -DskipTests package

# ---- test: runs the test suites inside the container --------------------------------------------------
FROM build AS test
# Run one fast test class once, so the test-time plugins are cached and `docker run` needs no network.
RUN ./mvnw -B -q test -Dtest=MoneyTest
ENTRYPOINT ["./mvnw", "-B", "-o"]
CMD ["test"]

# ---- runtime (default): runs the replay once and exits; JRE only ---------------------------------------
FROM eclipse-temurin:21-jre-alpine AS runtime
COPY --from=build /src/target/account-ledger-0.1.0-SNAPSHOT.jar /app/ledger.jar
USER nobody
ENTRYPOINT ["java", "-cp", "/app/ledger.jar", "ledger.adapter.in.replay.ReplayMain"]
