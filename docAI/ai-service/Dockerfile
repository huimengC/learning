FROM eclipse-temurin:21-jre

# 维护者信息
LABEL org.opencontainers.image.authors="qxk"

# 设定时区
ENV TZ=Asia/Shanghai

# 复制jar包到容器内
COPY target/ai-service-1.0.0.jar /app/ai-service.jar

# 设定工作目录
WORKDIR /app

# 暴露端口
EXPOSE 8083

# 启动应用
CMD ["java", "-jar", "ai-service.jar"]