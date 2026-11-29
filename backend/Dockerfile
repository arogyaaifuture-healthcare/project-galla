FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /w
COPY pom.xml . 
COPY src src
# Maven Central occasionally answers 429/5xx; retry the build a few times with a pause instead of failing the whole image.
RUN for i in 1 2 3 4 5; do mvn -B -q -DskipTests -Dmaven.wagon.http.retryHandler.count=5 package && exit 0; echo "Maven failed (attempt $i), retrying in $((i*20))s"; sleep $((i*20)); done; exit 1
FROM eclipse-temurin:21-jre
COPY --from=build /w/target/galla-api-*.jar /app.jar
USER 1000
ENTRYPOINT ["java","-XX:MaxRAMPercentage=75","-jar","/app.jar"]
