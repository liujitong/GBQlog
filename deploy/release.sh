#!/usr/bin/env bash
# 发布 GBQlog 新版本到 GitHub + Gitee（含热更新资产）。
#
# 令牌只从环境变量读取，禁止写入仓库：
#   GH_TOKEN=... GITEE_TOKEN=... ./deploy/release.sh 1.40.0
#
# 产物：
#   gbqlog-server-<ver>.jar
#   gbqlog-dist-<ver>.tar.gz
#   gbqlog-src-<ver>.tar.gz
set -euo pipefail

VERSION="${1:?用法: release.sh <version>，例如 1.40.0}"
VERSION="${VERSION#v}"
GH_TOKEN="${GH_TOKEN:?缺少 GH_TOKEN}"
GITEE_TOKEN="${GITEE_TOKEN:?缺少 GITEE_TOKEN}"
GH_REPO="${GH_REPO:-liujitong/GBQlog}"
GITEE_REPO="${GITEE_REPO:-liujitong/gbqlog}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${OUT:-$ROOT/.release/$VERSION}"

log() { echo "[release] $*"; }
mkdir -p "$OUT"

log "构建后端 $VERSION"
cd "$ROOT/backend"
mvn -B -q -DskipTests package
cp target/gbqlog-server.jar "$OUT/gbqlog-server-$VERSION.jar"

log "构建前端 $VERSION"
cd "$ROOT/frontend"
npm run build
tar -czf "$OUT/gbqlog-dist-$VERSION.tar.gz" -C dist .

log "打包源码"
cd "$ROOT"
tar -czf "$OUT/gbqlog-src-$VERSION.tar.gz" \
  --exclude=.git --exclude=node_modules --exclude=target --exclude=dist \
  --exclude=.release --exclude='*.log' .

gh_api="https://api.github.com/repos/$GH_REPO"
gh_headers=(-H "Authorization: token $GH_TOKEN" -H "User-Agent: gbqlog-release" -H "Accept: application/vnd.github+json")

log "创建 GitHub Release"
gh_json=$(curl -fsS -X POST "$gh_api/releases" "${gh_headers[@]}" \
  -H "Content-Type: application/json" \
  -d "{\"tag_name\":\"v$VERSION\",\"name\":\"GBQlog $VERSION\",\"body\":\"GBQlog $VERSION\",\"draft\":false,\"prerelease\":false}")
upload_url=$(printf '%s' "$gh_json" | sed -n 's/.*"upload_url"[[:space:]]*:[[:space:]]*"\([^"{]*\).*/\1/p')
[ -n "$upload_url" ] || { log "无法取得 GitHub upload_url"; exit 1; }
for f in "$OUT"/*; do
  log "上传 GitHub $(basename "$f")"
  curl -fsS -X POST "${upload_url}?name=$(basename "$f")" "${gh_headers[@]}" \
    -H "Content-Type: application/octet-stream" --data-binary @"$f" >/dev/null
done

log "创建 Gitee Release"
gitee_api="https://gitee.com/api/v5/repos/$GITEE_REPO"
gitee_json=$(curl -fsS -X POST "$gitee_api/releases?access_token=$GITEE_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{\"tag_name\":\"v$VERSION\",\"name\":\"GBQlog $VERSION\",\"body\":\"GBQlog $VERSION\",\"prerelease\":false,\"target_commitish\":\"master\"}")
gitee_id=$(printf '%s' "$gitee_json" | sed -n 's/.*"id"[[:space:]]*:[[:space:]]*\([0-9]*\).*/\1/p' | head -1)
[ -n "$gitee_id" ] || { log "无法取得 Gitee release id"; exit 1; }
for f in "$OUT"/*; do
  log "上传 Gitee $(basename "$f")"
  curl -fsS -X POST "$gitee_api/releases/$gitee_id/attach_files?access_token=$GITEE_TOKEN" \
    -F "file=@$f" >/dev/null
done

log "完成：v$VERSION（GitHub + Gitee）"