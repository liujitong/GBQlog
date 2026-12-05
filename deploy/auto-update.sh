#!/bin/sh
# GBQlog 自动/手动更新：同时检查 GitHub 与 Gitee Release，取较新的版本。
#
# 手动：  APP_DIR=/opt/gbqlog-release sh deploy/auto-update.sh
# 自动：  cron 示例见 docs/维护/自动更新.md
#
# 优先使用 Release 资产 gbqlog-server-<ver>.jar + gbqlog-dist-<ver>.tar.gz 做热更新；
# 资产不存在时回退到源码包 + docker compose 重建。
set -eu

APP_DIR="${APP_DIR:-/opt/gbqlog-release}"
REPO="${REPO:-liujitong/GBQlog}"
LOG_TAG="[gbqlog-update]"
log() { echo "$(date '+%F %T') $LOG_TAG $*"; }

# 避免两个实例同时跑
if command -v flock >/dev/null 2>&1; then
  exec 9>"$APP_DIR/.update.lock" || true
  if ! flock -n 9; then log "已有更新任务在运行，退出"; exit 0; fi
fi

gh_json=$(wget -qO- --timeout=20 "https://api.github.com/repos/$REPO/releases/latest" 2>/dev/null || true)
lower=$(echo "$REPO" | tr '[:upper:]' '[:lower:]')
gitee_json=$(wget -qO- --timeout=20 "https://gitee.com/api/v5/repos/$lower/releases/latest" 2>/dev/null || true)

get_tag() { printf '%s' "$1" | sed -n 's/.*"tag_name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -1; }
gh_tag=$(get_tag "$gh_json")
gitee_tag=$(get_tag "$gitee_json")
log "GitHub=${gh_tag:-无} Gitee=${gitee_tag:-无}"

if [ -z "$gh_tag" ] && [ -z "$gitee_tag" ]; then
  log "无法获取 GitHub/Gitee Release"; exit 1
fi

TAG=$(printf '%s\n%s\n' "$gh_tag" "$gitee_tag" | grep -v '^$' | sort -V | tail -1)
SOURCE="gitee"
[ "$TAG" = "$gh_tag" ] && SOURCE="github"
log "采用 $SOURCE 的 $TAG 版本"

CURRENT=$(wget -qO- --timeout=8 "http://127.0.0.1:8088/api/meta/config" 2>/dev/null \
  | sed -n 's/.*"version":"\([^"]*\)".*/\1/p' | head -1)
if [ -z "$CURRENT" ] && [ -f "$APP_DIR/backend/pom.xml" ]; then
  # 不能取第一个 <version>：那通常是 Spring Boot parent 的版本
  CURRENT=$(sed -n '/<artifactId>gbqlog-server<\/artifactId>/{n;s/.*<version>\([^<]*\)<\/version>.*/\1/p;}' "$APP_DIR/backend/pom.xml" | head -1)
fi
log "当前=$CURRENT 最新=$TAG"
NEWEST=$(printf '%s\n%s\n' "v$CURRENT" "$TAG" | sort -V | tail -1)
[ "$NEWEST" = "$TAG" ] && { log "已是最新，跳过"; exit 0; }

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
JAR=""; DIST=""
if [ "$SOURCE" = "github" ]; then
  JAR=$(printf '%s' "$gh_json" | grep -o 'https://[^"]*gbqlog-server[^"]*\.jar' | head -1)
  DIST=$(printf '%s' "$gh_json" | grep -o 'https://[^"]*gbqlog-dist[^"]*\.tar\.gz' | head -1)
else
  JAR=$(printf '%s' "$gitee_json" | grep -o 'https://[^"]*gbqlog-server[^"]*\.jar' | head -1)
  DIST=$(printf '%s' "$gitee_json" | grep -o 'https://[^"]*gbqlog-dist[^"]*\.tar\.gz' | head -1)
fi

if [ -n "$JAR" ] && [ -n "$DIST" ]; then
  log "下载 Release 热更新资产"
  wget -qO "$TMP/server.jar" --timeout=300 "$JAR" || { log "jar 下载失败"; JAR=""; }
  wget -qO "$TMP/dist.tar.gz" --timeout=300 "$DIST" || { log "dist 下载失败"; DIST=""; }
  if [ -s "$TMP/server.jar" ] && [ -s "$TMP/dist.tar.gz" ] && [ -f "$APP_DIR/deploy/hot-update.sh" ]; then
    log "执行热更新"
    BACKEND_CONTAINER="${BACKEND_CONTAINER:-gbqlog-backend}" \
    WEB_CONTAINER="${WEB_CONTAINER:-gbqlog-web}" \
    GBQLOG_BASE_URL="${GBQLOG_BASE_URL:-http://127.0.0.1:8088}" \
      sh "$APP_DIR/deploy/hot-update.sh" "$TMP/server.jar" "$TMP/dist.tar.gz"
    log "热更新完成：$TAG"
    exit 0
  fi
fi

# 回退：源码包 + compose 重建
log "未找到热更新资产，回退源码重建"
SRC="$TMP/src.tar.gz"
if [ "$SOURCE" = "github" ]; then
  wget -qO "$SRC" --timeout=300 "https://github.com/$REPO/archive/refs/tags/$TAG.tar.gz" \
    || wget -qO "$SRC" --timeout=300 "https://gitee.com/$lower/repository/archive/$TAG.tar.gz"
else
  wget -qO "$SRC" --timeout=300 "https://gitee.com/$lower/repository/archive/$TAG.tar.gz" \
    || wget -qO "$SRC" --timeout=300 "https://github.com/$REPO/archive/refs/tags/$TAG.tar.gz"
fi
tar -xzf "$SRC" -C "$TMP"
SRC_DIR=$(find "$TMP" -maxdepth 1 -mindepth 1 -type d ! -name 'src*' | head -1)
[ -d "$SRC_DIR/backend" ] || { log "源码包结构异常"; exit 1; }

[ -f "$APP_DIR/docker/.env" ] && cp -a "$APP_DIR/docker/.env" "$TMP/env.backup"
rm -rf "$APP_DIR/backend" "$APP_DIR/frontend" "$APP_DIR/docs"
cp -a "$SRC_DIR/backend" "$SRC_DIR/frontend" "$SRC_DIR/docs" "$APP_DIR/" 2>/dev/null || true
cp -a "$SRC_DIR/deploy" "$APP_DIR/" 2>/dev/null || true
mkdir -p "$APP_DIR/docker"
cp -a "$SRC_DIR/docker/docker-compose.yml" "$SRC_DIR/docker/mysql" "$APP_DIR/docker/" 2>/dev/null || true
[ -f "$TMP/env.backup" ] && cp -a "$TMP/env.backup" "$APP_DIR/docker/.env"
[ -f "$APP_DIR/docker/.env" ] || cp -a "$SRC_DIR/docker/.env.example" "$APP_DIR/docker/.env"

log "重建并启动容器"
cd "$APP_DIR/docker"
docker compose up -d --build
log "更新完成：$TAG"