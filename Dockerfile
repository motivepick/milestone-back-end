FROM maven:3-eclipse-temurin-21 AS build
WORKDIR /usr/src/milestone-back-end
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src src
RUN mvn -B package -DskipTests && cp target/milestone-back-end-*.jar app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /usr/src/milestone-back-end/app.jar .
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
