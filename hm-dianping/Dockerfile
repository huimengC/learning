# yudao-cloud yudao-gateway/Dockerfile; Java 21 matches the verified Boot 4 build.
FROM eclipse-temurin:21-jre
ENV TZ=Asia/Shanghai
WORKDIR /app
COPY target/hm-dianping-0.0.1-SNAPSHOT.jar /app/app.jar
EXPOSE 8081
CMD ["java", "-jar", "/app/app.jar"]
