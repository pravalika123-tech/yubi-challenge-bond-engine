FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
COPY tests ./tests
RUN mvn -q -DskipTests=false test package

FROM eclipse-temurin:17.0.21.1_2-jre
WORKDIR /app
COPY --from=build /app/target/bond-pricing-engine-1.0.0.jar /app/app.jar
COPY --from=build /app/tests/test-data/sample_bonds.json /app/tests/test-data/sample_bonds.json
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
CMD ["--input", "/app/tests/test-data/sample_bonds.json", "--benchmark", "5"]
