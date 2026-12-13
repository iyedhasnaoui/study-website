FROM eclipse-temurin:17-jre
COPY pdf-render-worker.jar /worker.jar
USER 65534:65534
ENTRYPOINT ["java", "-Xmx320m", "-Djava.awt.headless=true", "-jar", "/worker.jar"]
