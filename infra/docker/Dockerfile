FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --chown=10001:10001 app.jar app.jar
USER 10001:10001
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
