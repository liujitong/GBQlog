#!/usr/bin/env bash
# GBQlog 热更新：不重建 Docker 镜像、不碰数据库卷，只替换后端 jar / 前端静态文件。
#
# 用法（在服务器上，文件已上传到任意路径）：
#   ./hot-update.sh /tmp/gbqlog-server.jar /tmp/gbqlog-dist.tar.gz
#   ./hot-update.sh /tmp/gbqlog-server.jar            # 只更新后端
#   ./hot-update.sh "" /tmp/gbqlog-dist.tar.gz        # 只更新前端
#
# 特点：
# - 后端：docker cp 新 jar 到容器 -> restart；失败自动回滚旧 jar。
# - 前端：解压 dist 后 docker cp -> nginx -s reload，不重启容器。
# - 不执行任何数据库回填；Flyway 只在 jar 内已有新迁移时自行执行。
set -euo pipefail

JAR="${1:-}"
DIST="${2:-}"
BACKEND="${BACKEND_CONTAINER:-gbqlog-backend}"
WEB="${WEB_CONTAINER:-gbqlog-web}"
BASE="${GBQLOG_BASE_URL:-http://127.0.0.1:8088}"
STAMP="$(date +%Y%m%d-%H%M%S)"
TMP="$(mktemp -d /tmp/gbqlog-hot.XXXXXX)"
trap 'rm -rf "$TMP"' EXIT

log() { printf '[hot-update] %s\n' "$*"; }
fail() { printf '[hot-update][ERROR] %s\n' "$*" >&2; exit 1; }

wait_api() {
  local tries="${1:-40}"
  for _ in $(seq 1 "$tries"); do
    # 优先在容器内自检：生产编排里后端 8080 不发布到宿主机，
    # 宿主机 curl 打不通是正常的，不能据此判定更新失败。
    if docker exec "$BACKEND" wget -q -T 3 -O /dev/null http://127.0.0.1:8080/api/meta/config >/dev/null 2>&1; then
      return 0
    fi
    if command -v curl >/dev/null 2>&1; then
      curl -fsS --max-time 3 "$BASE/api/meta/config" >/dev/null 2>&1 && return 0
    else
      wget -q -T 3 -O /dev/null "$BASE/api/meta/config" >/dev/null 2>&1 && return 0
    fi
    sleep 1
  done
  return 1
}

[ -n "$JAR" ] || [ -n "$DIST" ] || fail "至少提供 jar 或前端 dist 之一"

if [ -n "$JAR" ]; then
  [ -f "$JAR" ] || fail "jar 不存在：$JAR"
  log "备份旧 jar"
  docker cp "$BACKEND:/app/app.jar" "$TMP/app.jar.bak" >/dev/null
  log "替换后端 jar"
  docker cp "$JAR" "$BACKEND:/app/app.jar" >/dev/null
  log "重启后端"
  docker restart "$BACKEND" >/dev/null
  if ! wait_api 60; then
    log "健康检查失败，回滚旧 jar"
    docker cp "$TMP/app.jar.bak" "$BACKEND:/app/app.jar" >/dev/null
    docker restart "$BACKEND" >/dev/null
    wait_api 60 || true
    fail "后端更新失败，已回滚"
  fi
  log "后端更新成功"
fi

if [ -n "$DIST" ]; then
  [ -f "$DIST" ] || fail "dist 压缩包不存在：$DIST"
  log "备份旧前端"
  docker exec "$WEB" sh -c 'rm -rf /usr/share/nginx/html.bak && cp -a /usr/share/nginx/html /usr/share/nginx/html.bak'
  log "解压并替换前端"
  mkdir -p "$TMP/dist"
  tar -xzf "$DIST" -C "$TMP/dist"
  docker cp "$TMP/dist/." "$WEB:/usr/share/nginx/html/" >/dev/null
  docker exec "$WEB" nginx -s reload >/dev/null 2>&1 || docker restart "$WEB" >/dev/null
  if ! wait_api 20; then
    log "健康检查失败，回滚前端"
    docker exec "$WEB" sh -c 'rm -rf /usr/share/nginx/html && mv /usr/share/nginx/html.bak /usr/share/nginx/html'
    docker exec "$WEB" nginx -s reload >/dev/null 2>&1 || docker restart "$WEB" >/dev/null
    fail "前端更新失败，已回滚"
  fi
  log "前端更新成功"
fi

log "完成（$STAMP）。数据库卷未改动。"