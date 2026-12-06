#!/bin/sh
# GBQlog 后端启动入口：运行 jar 放在命名卷 /app/runtime；镜像内 jar 只做首启播种。
set -eu

RUNTIME_DIR=/app/runtime
RUNTIME_JAR="$RUNTIME_DIR/app.jar"
IMAGE_JAR=/app/app.jar

mkdir -p "$RUNTIME_DIR"
if [ ! -s "$RUNTIME_JAR" ]; then
  echo "[entrypoint] 首次启动：从镜像播种运行 jar -> $RUNTIME_JAR"
  cp "$IMAGE_JAR" "$RUNTIME_JAR"
fi

if [ "$(id -u)" = "0" ]; then
  chown -R gbqlog:gbqlog "$RUNTIME_DIR" 2>/dev/null || true
  exec su -s /bin/sh gbqlog -c "exec java $JAVA_OPTS -jar $RUNTIME_JAR"
fi

exec java $JAVA_OPTS -jar "$RUNTIME_JAR"