FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY common-lib ./common-lib
COPY admin-api ./admin-api
WORKDIR /app/common-lib
RUN mvn -B clean install -DskipTests
WORKDIR /app/admin-api
RUN mvn -B clean package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/admin-api/target/admin-api-*.jar app.jar
EXPOSE 8090
HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
  CMD wget --quiet --tries=1 --spider http://127.0.0.1:8090/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
