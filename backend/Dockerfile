# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -ntp -q -Djava.version=21 dependency:go-offline
COPY src src
RUN ./mvnw -B -ntp -q -Djava.version=21 -DskipTests package && cp target/*.jar /app.jar

FROM eclipse-temurin:21-jre
RUN groupadd --system lexora && useradd --system --gid lexora --home /app --shell /usr/sbin/nologin lexora \
    && mkdir -p /app/data/documents && chown -R lexora:lexora /app
WORKDIR /app
COPY --from=build /app.jar app.jar
USER lexora
ENV SPRING_PROFILES_ACTIVE=prod STORAGE_LOCAL_PATH=/app/data/documents JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8081
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD ["sh", "-c", "wget -qO- http://127.0.0.1:8081/actuator/health/liveness >/dev/null || exit 1"]
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
