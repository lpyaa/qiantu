FROM node:22-bookworm-slim AS build
WORKDIR /src
RUN npm install -g pnpm@10
COPY ydjz_web_v2/package.json ydjz_web_v2/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY ydjz_web_v2/ ./
RUN pnpm run build

# 使用官方 Nginx Alpine 镜像（锁定版本，避免 latest 飘动）
# v2.8.0 起从 nginx:latest 切到 nginx:1.27-alpine，体积 146MB → ~50MB
FROM nginx:1.27-alpine

# 维护者信息
LABEL maintainer="Mecy@deep-blue.cloud"

# 将dist目录拷贝到Nginx的默认HTML目录
COPY --from=build /src/dist/ /usr/share/nginx/html/

# 将nginx配置文件拷贝到镜像中
COPY nginx/default.conf /etc/nginx/conf.d/default.conf

# 创建一个空的resources目录
RUN mkdir -p /usr/share/nginx/html/resources

# 暴露80端口
EXPOSE 80

# 启动Nginx
CMD ["nginx", "-g", "daemon off;"]
