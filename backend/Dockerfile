# ---------- 构建阶段 ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# 可选 Maven 镜像：国内/内网构建时设成阿里云、腾讯云或私有仓库，
# 例如 docker compose build --build-arg MAVEN_MIRROR=https://maven.aliyun.com/repository/public
# 留空则走 Maven 中央仓库，行为与不用镜像时完全一致。
ARG MAVEN_MIRROR=
RUN if [ -n "$MAVEN_MIRROR" ]; then \
        mkdir -p /root/.m2 && \
        printf '%s\n' \
          '<?xml version="1.0" encoding="UTF-8"?>' \
          '<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">' \
          '  <mirrors>' \
          '    <mirror>' \
          '      <id>build-mirror</id>' \
          '      <name>build mirror</name>' \
          "      <url>${MAVEN_MIRROR}</url>" \
          '      <mirrorOf>central</mirrorOf>' \
          '    </mirror>' \
          '  </mirrors>' \
          '</settings>' > /root/.m2/settings.xml; \
    fi

# 先拷贝 pom，利用 Docker 层缓存加速依赖下载
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package && \
    cp target/gbqlog-server.jar /build/app.jar

# ---------- 运行阶段 ----------
FROM eclipse-temurin:21-jre-alpine
LABEL org.opencontainers.image.title="gbqlog-server" \
      org.opencontainers.image.description="GBQlog 业余无线电日志管理系统后端" \
      org.opencontainers.image.licenses="MIT"

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=prod \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"

WORKDIR /app
# 镜像内 jar 只是“出厂底座”；实际运行版本在 /app/runtime 命名卷中，
# 由自动更新写入。首次启动时 entrypoint 会从镜像 jar 播种。
COPY --from=build /build/app.jar /app/app.jar
COPY entrypoint.sh /usr/local/bin/gbqlog-entrypoint.sh
RUN chmod +x /usr/local/bin/gbqlog-entrypoint.sh

RUN addgroup -S gbqlog && adduser -S -G gbqlog gbqlog && \
    mkdir -p /app/logs /app/uploads /app/runtime && \
    chown -R gbqlog:gbqlog /app

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=5 \
    CMD wget -qO- http://127.0.0.1:8080/api/meta/config >/dev/null 2>&1 || exit 1

# entrypoint 以 root 启动只为给卷做一次 chown，随后立刻 su 到 gbqlog 运行 Java。
ENTRYPOINT ["/usr/local/bin/gbqlog-entrypoint.sh"]