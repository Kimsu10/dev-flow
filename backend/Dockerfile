
# Stage 1: Build
FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

COPY gradlew .
COPY gradle ./gradle
COPY build.gradle settings.gradle ./

RUN chmod +x gradlew

COPY src ./src

# Run tests
RUN ./gradlew test --no-daemon

# Build application
RUN ./gradlew bootJar --no-daemon

# Stage 2: Runtime
FROM eclipse-temurin:21-jre

WORKDIR /app

RUN groupadd --system devflow \
    && useradd --system --gid devflow devflow

COPY --from=build --chown=devflow:devflow /app/build/libs/*.jar app.jar

USER devflow

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
