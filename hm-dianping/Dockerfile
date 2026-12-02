# yudao-cloud yudao-gateway/Dockerfile; Java 17 matches the verified Boot 4 build.
FROM eclipse-temurin:17-jre
ENV TZ=Asia/Shanghai
WORKDIR /app
COPY target/hm-dianping-0.0.1-SNAPSHOT.jar /app/app.jar
EXPOSE 8081
CMD ["java", "-jar", "/app/app.jar"]
