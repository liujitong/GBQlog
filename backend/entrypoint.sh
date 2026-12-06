#!/bin/sh
# GBQlog 后端启动入口。
#
# 运行版本放在命名卷 /app/runtime 中；镜像里的 /app/app.jar 只作为首次播种的
# “底座”。这样自动更新替换的是卷里的 jar，docker compose up -d 重建容器时
# 仍然会读取卷里的新版本，而不会退回镜像内旧 jar。
set -eu

RUNTIME_DIR=/app/runtime
RUNTIME_JAR="$RUNTIME_DIR/app.jar"
IMAGE_JAR=/app/app.jar

mkdir -p "$RUNTIME_DIR"
if [ ! -s "$RUNTIME_JAR" ]; then
  echo "[entrypoint] 首次启动：从镜像播种运行 jar -> $RUNTIME_JAR"
  cp "$IMAGE_JAR" "$RUNTIME_JAR"
fi

# 卷可能是 root 创建的（例如手工迁移），启动时统一交给 gbqlog 用户
if [ "$(id -u)" = "0" ]; then
  chown -R gbqlog:gbqlog "$RUNTIME_DIR" 2>/dev/null || true
  exec su -s /bin/sh gbqlog -c "exec java $JAVA_OPTS -jar $RUNTIME_JAR"
fi

# 已经是非 root（镜像被 --user 覆盖）时直接运行
exec java $JAVA_OPTS -jar "$RUNTIME_JAR"