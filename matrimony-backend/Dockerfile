
FROM eclipse-temurin:25-jdk-noble AS build

WORKDIR /app

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/main/ src/main/

RUN sh ./mvnw -B -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre-noble

RUN apt-get update \
    && apt-get install -y --no-install-recommends fontconfig fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY --from=build /app/target/matrimony-backend-0.0.1-SNAPSHOT.jar app.jar

ENTRYPOINT ["java", "-Djava.awt.headless=true", "-jar", "app.jar"]
