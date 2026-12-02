#!/bin/sh
# GBQlog 自动更新脚本：从 GitHub/Gitee Release 下载最新源码并重建容器。
# 用法：
#   APP_DIR=/opt/gbqlog-release sh deploy/auto-update.sh
# 定时任务（每天 04:00）：
#   0 4 * * * APP_DIR=/opt/gbqlog-release /bin/sh /opt/gbqlog-release/deploy/auto-update.sh >> /var/log/gbqlog-update.log 2>&1
set -eu

APP_DIR="${APP_DIR:-/opt/gbqlog-release}"
REPO="${REPO:-liujitong/GBQlog}"
LOG_TAG="[gbqlog-update]"

log() { echo "$(date '+%F %T') $LOG_TAG $*"; }

TAG=$(wget -qO- --timeout=15 "https://api.github.com/repos/$REPO/releases/latest" 2>/dev/null \
  | sed -n 's/.*"tag_name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -1)
[ -n "$TAG" ] || TAG=$(wget -qO- --timeout=15 "https://gitee.com/api/v5/repos/$(echo "$REPO" | tr '[:upper:]' '[:lower:]')/releases/latest" 2>/dev/null \
  | sed -n 's/.*"tag_name"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -1)
[ -n "$TAG" ] || { log "无法获取最新 Release"; exit 1; }

CURRENT=""
[ -f "$APP_DIR/backend/pom.xml" ] && CURRENT=$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$APP_DIR/backend/pom.xml" | head -1)
log "当前=$CURRENT 最新=$TAG"
NEWEST=$(printf '%s\n%s\n' "v$CURRENT" "$TAG" | sort -V | tail -1)
[ "$NEWEST" = "$TAG" ] || { log "已是最新，跳过"; exit 0; }

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
SRC="$TMP/src.tar.gz"
if ! wget -qO "$SRC" --timeout=120 "https://github.com/$REPO/archive/refs/tags/$TAG.tar.gz"; then
  wget -qO "$SRC" --timeout=120 "https://gitee.com/$(echo "$REPO" | tr '[:upper:]' '[:lower:]')/repository/archive/$TAG.tar.gz"
fi
tar -xzf "$SRC" -C "$TMP"
SRC_DIR=$(find "$TMP" -maxdepth 1 -mindepth 1 -type d | head -1)
[ -d "$SRC_DIR/backend" ] || { log "源码包结构异常"; exit 1; }

mkdir -p "$APP_DIR"
log "备份数据库与配置"
if [ -d "$APP_DIR/docker" ] && [ -f "$APP_DIR/docker/.env" ]; then
  cp -a "$APP_DIR/docker/.env" "$TMP/env.backup"
fi

log "替换源码（保留 docker/.env 与数据卷）"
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