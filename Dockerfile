FROM maven:3.9-eclipse-temurin-25 AS build

WORKDIR /workspace
COPY pom.xml mvnw ./
COPY .mvn .mvn
RUN chmod +x mvnw
RUN ./mvnw -B dependency:go-offline

COPY src src
RUN ./mvnw -B package -DskipTests

FROM eclipse-temurin:25-jre

# 時區固定為台北，不依賴 docker-compose 的 TZ（直接 docker run 或其他平台也一樣）。
ENV TZ=Asia/Taipei

# curl is used only by the Docker Compose healthcheck (/actuator/health/liveness).
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# 以非 root 帳號執行：固定 UID/GID 10001，避免與基底映像或主機上的既有帳號重疊。
RUN groupadd --system --gid 10001 clinic \
    && useradd --system --uid 10001 --gid clinic --no-create-home --shell /usr/sbin/nologin clinic

WORKDIR /app
COPY --from=build --chown=root:root --chmod=0444 /workspace/target/*.jar app.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-Duser.timezone=Asia/Taipei", "-jar", "/app/app.jar"]
