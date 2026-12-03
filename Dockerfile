# syntax=docker/dockerfile:1
#
# Multi-stage build: a JDK image compiles the jar, a smaller JRE-only image runs it.
#   docker build -t slotguard .
#   docker run --rm -p 8080:8080 --env-file <your env file> slotguard
# Runtime configuration comes only from environment variables (see render.yaml for the full list).

# ---- Build -------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

# Dependencies first: this layer is rebuilt only when pom.xml changes, not on every code change.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline

COPY src/ src/
# Tests do not run here: they need Docker (Testcontainers) and already ran in CI ("./mvnw verify")
# before any deploy. The package phase also puts the OpenTelemetry Java agent, at the version pinned
# in pom.xml, in target/otel/ (maven-dependency-plugin).
RUN ./mvnw -B -q package -DskipTests \
 && cp target/slotguard-*.jar application.jar \
 && java -Djarmode=tools -jar application.jar extract --layers --launcher --destination extracted

# ---- Run ---------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Never run as root.
RUN addgroup -S slotguard && adduser -S slotguard -G slotguard
USER slotguard

# Spring Boot layers, from the least to the most often changed, so a code change only replaces the
# small last layer.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
COPY --from=build /workspace/target/otel/opentelemetry-javaagent.jar ./opentelemetry-javaagent.jar

# Non-secret defaults; everything else (database, broker, JWT key, OTLP endpoint and credentials)
# is set by the platform. Tracing setup and the reason for each value: README "Observability".
ENV SPRING_PROFILES_ACTIVE=prod \
    OTEL_SERVICE_NAME=slotguard \
    OTEL_TRACES_SAMPLER=parentbased_always_on \
    OTEL_METRICS_EXPORTER=none \
    OTEL_LOGS_EXPORTER=none \
    OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED=false

EXPOSE 8080

# Memory: sized for a 512 MB instance (Render free tier) from measurements, see ADR 0008. Outside the
# heap this app needs about 300 MB under load (metaspace ~120, code ~45-85, symbols ~45: the agent
# instruments thousands of classes), so the heap gets what is left, with a safety margin.
#   MaxRAMPercentage=40:    heap limit = 40% of the container (205 MB of 512).
#   ReservedCodeCacheSize:  caps the JIT code cache (it reached 83 MB uncapped; 64 MB is enough).
#   UseSerialGC:            the smallest collector footprint; fine for one or two CPUs.
#   ExitOnOutOfMemoryError: die and let the platform restart, rather than limp on.
# Extra JVM flags can be added with JAVA_TOOL_OPTIONS; OTEL_JAVAAGENT_ENABLED=false turns tracing off.
ENTRYPOINT ["java", \
    "-javaagent:/app/opentelemetry-javaagent.jar", \
    "-XX:MaxRAMPercentage=40", \
    "-XX:ReservedCodeCacheSize=64m", \
    "-XX:+UseSerialGC", \
    "-XX:+ExitOnOutOfMemoryError", \
    "org.springframework.boot.loader.launch.JarLauncher"]
