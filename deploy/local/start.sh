#!/usr/bin/env bash
# 本机开发:启动 Kong、静态文件服务和 Postgres,manager 在 IDE 里运行。可以重复执行,不会清空数据。
# 项目根目录没有 .env 时,生成一份供 manager 使用。
# 用法:./deploy/local/start.sh
set -euo pipefail
cd "$(dirname "$0")" # deploy/local

die() { echo "错误:$*" >&2; exit 1; }
for c in docker openssl; do command -v "$c" >/dev/null || die "缺少命令 $c"; done
docker info >/dev/null 2>&1 || die "无法连接 Docker:确认它已启动,且当前用户有权限"
docker compose version >/dev/null 2>&1 || die "缺少 Docker Compose 插件"

env_value() { if [[ -f .env ]]; then sed -n "s/^$1=//p" .env | tail -1; fi; } # 读取 deploy/local/.env 里的值,没有时为空

# Kong 启动时 kong.yml 必须存在。先放一份空配置,manager 启动后会按数据库重新下发
mkdir -p data/kong data/sites
[[ -s data/kong/kong.yml ]] || echo '_format_version: "3.0"' > data/kong/kong.yml

# manager 的工作目录是项目根目录,从那里的 .env 读取设置
if [[ ! -f ../../.env ]]; then
  db_port=$(env_value DB_PORT) admin_port=$(env_value KONG_ADMIN_PORT)
  (
    umask 077
    cat > ../../.env <<ENV
# 由 deploy/local/start.sh 生成,在 IDE 里运行 GatewayApplication 时使用。工作目录必须是项目根目录
GATEWAY_ADMIN_KEY=$(openssl rand -hex 32)
GATEWAY_MASTER_KEY=$(openssl rand -hex 32)
DB_URL=jdbc:postgresql://localhost:${db_port:-5432}/gateway
DB_USER=gateway
DB_PASSWORD=gateway
KONG_ADMIN_URL=http://localhost:${admin_port:-8001}
KONG_CONFIG_FILE=deploy/local/data/kong/kong.yml
SITES_DIR=deploy/local/data/sites
ENV
  )
  echo "已生成项目根目录的 .env,在 IDE 里运行 GatewayApplication 时使用"
fi

if ! docker compose up -d --wait --wait-timeout 120; then
  docker compose ps -a
  docker compose logs --tail 40
  die "启动失败,原因见上面的日志"
fi
docker compose exec -T static nginx -t </dev/null || die "deploy/local/nginx/default.conf 有错误"
docker compose exec -T static nginx -s reload </dev/null
docker compose ps
port=$(env_value HTTP_PORT)
echo
echo "启动完成。在 IDE 里运行 GatewayApplication,工作目录设为项目根目录。"
echo "API:http://127.0.0.1:8080/api/v1,管理员 API Key 在项目根目录 .env 的 GATEWAY_ADMIN_KEY"
echo "网站:curl -H 'Host: 域名' http://127.0.0.1:${port:-8000}/"
