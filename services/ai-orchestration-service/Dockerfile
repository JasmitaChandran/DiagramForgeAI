FROM maven:3.9.16-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /source
COPY pom.xml .
COPY infrastructure/java/common infrastructure/java/common
COPY infrastructure/java/servlet infrastructure/java/servlet
COPY infrastructure/java/client infrastructure/java/client
COPY services/ai-orchestration-service/pom.xml services/ai-orchestration-service/
COPY services/ai-orchestration-service/src services/ai-orchestration-service/src
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -f services/ai-orchestration-service/pom.xml package -DskipTests

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443
WORKDIR /app
COPY --from=build /source/services/ai-orchestration-service/target/*.jar service.jar
USER 10001:10001
ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 8082
ENTRYPOINT ["java","-XX:MaxRAMPercentage=60","-jar","service.jar"]
