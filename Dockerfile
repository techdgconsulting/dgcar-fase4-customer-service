FROM eclipse-temurin:17-jre
WORKDIR /app
COPY target/customer-service-0.1.0-SNAPSHOT.jar /app/customer-service.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/customer-service.jar"]
