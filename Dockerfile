# Build context: the parent banking directory; only service source and public dependencies are copied.
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /workspace
COPY obs-audit-service/pom.xml obs-audit-service/pom.xml
COPY obs-audit-service/api obs-audit-service/api
COPY obs-audit-service/app/pom.xml obs-audit-service/app/pom.xml
RUN mvn -B -ntp -f obs-audit-service/pom.xml -pl api -am install -DskipTests
COPY obs-settings-service/pom.xml obs-settings-service/pom.xml
COPY obs-settings-service/api obs-settings-service/api
COPY obs-settings-service/client obs-settings-service/client
COPY obs-settings-service/app obs-settings-service/app
RUN mvn -B -ntp -f obs-settings-service/pom.xml package -DskipTests

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/obs-settings-service/app/target/obs-settings-app-0.1.0-SNAPSHOT.jar /app/settings.jar
USER 10001:10001
EXPOSE 8098 9098
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/settings.jar"]
