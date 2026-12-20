FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 wallet
USER 10001
COPY build/libs/*-1.0.0.jar /app.jar
EXPOSE 8081 8082
ENTRYPOINT ["java", "-jar", "/app.jar"]
