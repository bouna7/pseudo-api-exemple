# Construit l'application, puis ne garde que Java et le jar.
FROM eclipse-temurin:21-jdk AS construction
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B package

FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home site
USER site
COPY --from=construction /src/target/pseudo-api-exemple-0.0.1-SNAPSHOT.jar /app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app.jar"]
