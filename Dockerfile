FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY collector/pom.xml collector/pom.xml
COPY operations/pom.xml operations/pom.xml
COPY collector/src collector/src
COPY operations/src operations/src
ARG SERVICE=collector
RUN mvn -B -pl ${SERVICE} -am package -DskipTests
RUN cp ${SERVICE}/target/${SERVICE}-1.0.0.jar /app.jar
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd -r app && useradd -r -g app app
COPY --from=build /app.jar .
USER app
EXPOSE 8080 8081
ENTRYPOINT ["java","-jar","/app/app.jar"]
