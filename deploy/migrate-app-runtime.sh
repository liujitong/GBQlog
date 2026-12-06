#!/bin/sh
# 一次性迁移：把“已自动更新过、目前只在容器可写层里的 /app/app.jar”
# 放进新的命名卷 gbqlog-app-runtime，避免升级到 app-runtime 方案后第一次
# docker compose up -d 退回镜像里的旧 jar。
#
# 用法（在宿主机 docker 目录执行，**先于**修改 compose 后 up -d）：
#   sh deploy/migrate-app-runtime.sh
#
# 可用环境变量覆盖：
#   BACKEND_CONTAINER=gbqlog-backend
#   APP_RUNTIME_VOLUME=gbqlog-app-runtime
set -eu

CONTAINER="${BACKEND_CONTAINER:-gbqlog-backend}"
VOLUME="${APP_RUNTIME_VOLUME:-gbqlog-app-runtime}"

if ! docker inspect "$CONTAINER" >/dev/null 2>&1; then
  echo "错误：找不到容器 $CONTAINER；请在旧后端容器仍存在时运行本脚本。" >&2
  exit 1
fi

IMAGE="$(docker inspect --format '{{.Config.Image}}' "$CONTAINER")"
TMPDIR="$(mktemp -d)"
trap 'rm -rf "$TMPDIR"' EXIT INT TERM

echo "==> 从 $CONTAINER 复制当前运行 jar（可能已经被页面内更新过）"
docker cp "$CONTAINER:/app/app.jar" "$TMPDIR/app.jar"
ls -lh "$TMPDIR/app.jar"

echo "==> 检查卷 $VOLUME 是否已经播种"
if docker run --rm --user 0 --entrypoint sh \
      -v "$VOLUME:/runtime" "$IMAGE" \
      -c 'test -s /runtime/app.jar' >/dev/null 2>&1; then
  echo "卷里已有 app.jar，不覆盖；如需强制重播请先备份后手工删除卷内文件。"
  exit 0
fi

echo "==> 创建卷并播种（属主 100:101，供 gbqlog 用户写入）"
docker volume create "$VOLUME" >/dev/null
docker run --rm --user 0 --entrypoint sh \
  -v "$VOLUME:/runtime" -v "$TMPDIR:/seed:ro" "$IMAGE" \
  -c 'mkdir -p /runtime && cp /seed/app.jar /runtime/app.jar && chown -R 100:101 /runtime'

echo "==> 完成。当前卷内容："
docker run --rm --user 0 --entrypoint sh \
  -v "$VOLUME:/runtime" "$IMAGE" -c 'ls -lh /runtime'
echo
echo "下一步：更新 docker-compose.yml（挂 app-runtime:/app/runtime）与后端镜像，"
echo "然后执行 docker compose up -d。升级后 /api/meta/config 的 version 应保持更新后的版本。"