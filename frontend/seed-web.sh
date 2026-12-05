#!/bin/sh
# 首次启动时把镜像里的默认前端文件放进共享卷；后续由后端自更新写入。
set -e
if [ ! -f /usr/share/nginx/html/index.html ]; then
  cp -a /opt/web-default/. /usr/share/nginx/html/
fi
# 后端容器（非 root）需要写入这个卷
chmod -R a+rwX /usr/share/nginx/html