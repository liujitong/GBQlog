# ---------- 构建阶段 ----------
FROM node:22-alpine AS build
WORKDIR /build

# 可选 npm 镜像：国内/内网构建可设 --build-arg NPM_REGISTRY=https://registry.npmmirror.com
ARG NPM_REGISTRY=
RUN if [ -n "$NPM_REGISTRY" ]; then npm config set registry "$NPM_REGISTRY"; fi

COPY package.json package-lock.json* ./
RUN npm ci --no-audit --no-fund || npm install --no-audit --no-fund

COPY . .
RUN npm run build

# ---------- 运行阶段 ----------
FROM nginx:1.27-alpine
LABEL org.opencontainers.image.title="gbqlog-web" \
      org.opencontainers.image.description="GBQlog 业余无线电日志管理系统前端"

ENV TZ=Asia/Shanghai
COPY --from=build /build/dist /opt/web-default
COPY seed-web.sh /docker-entrypoint.d/40-seed-web.sh
RUN chmod +x /docker-entrypoint.d/40-seed-web.sh && mkdir -p /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -qO- http://127.0.0.1/ >/dev/null 2>&1 || exit 1
