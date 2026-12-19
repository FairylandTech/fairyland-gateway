#!/usr/bin/env bash
# 在测试服务器的源码目录里安装或更新网关,manager 用本地代码构建。可以重复执行,不会覆盖已有的 .env 和数据。
# .env、data 和 backups 都在 deploy/dev 里。
set -euo pipefail
cd "$(dirname "$0")" # deploy/dev

. ./lib.sh
require openssl

# 0.2.3 以前,.env、data 和 backups 在项目根目录。停止旧容器后移到这里,网站会短暂中断。
# 只认 install.sh 生成的 .env(有 KONG_UID),避免误移本机运行 manager 用的 .env。
# 0.1.1 及更早版本的数据库在 Docker 卷里,项目根目录可能没有 data,下面的旧版本升级会处理
if [[ ! -e .env && -f ../../.env ]] && grep -q '^KONG_UID=.' ../../.env; then
  for d in data backups; do
    [[ ! -e $d || ! -e ../../$d ]] || die "deploy/dev/$d 已经存在,请先把它移到别处,再运行本脚本"
  done
  # 先构建,失败时旧的网关继续运行
  docker compose --env-file ../../.env build manager || die "manager 构建失败,原因见上面的输出"
  echo "把项目根目录的 .env、data 和 backups 移到 deploy/dev,需要先停止旧容器……"
  project=$(sed -n 's/^COMPOSE_PROJECT_NAME=//p' ../../.env | tail -1)
  containers=$(docker ps -aq --filter "label=com.docker.compose.project=${project:-gateway}")
  if [[ -n $containers ]]; then docker rm -f $containers >/dev/null; fi
  mv ../../.env .env
  for d in data backups; do
    if [[ -d ../../$d ]]; then mv "../../$d" "$d"; fi
  done
  echo "已移动。定时备份的命令要改为 ./deploy/dev/backup.sh,备份在 deploy/dev/backups"
fi

# set_if_empty <名称> <值>:.env 里没有或为空时才写入
set_if_empty() {
  grep -q "^$1=." .env && return
  (
    umask 077
    awk -F= -v k="$1" -v v="$2" '$1 == k { print k "=" v; done = 1; next } { print }
      END { if (!done) print k "=" v }' .env > .env.tmp
  )
  mv .env.tmp .env
  echo "已在 .env 中设置 $1"
}

if [[ -f .env ]]; then
  # 以前的版本默认使用 fairyland-gateway-net 网络。已安装的网关沿用它,已接入的后端容器不用改
  if docker network inspect fairyland-gateway-net >/dev/null 2>&1; then set_if_empty GATEWAY_NET fairyland-gateway-net; fi
else
  ( umask 077; cat .env.example > .env )
fi
set_if_empty GATEWAY_ADMIN_KEY "$(openssl rand -hex 32)"
set_if_empty GATEWAY_MASTER_KEY "$(openssl rand -hex 32)"
set_if_empty DB_PASSWORD "$(openssl rand -hex 24)"
set_if_empty KONG_UID "$(docker run --rm --entrypoint id "$KONG_IMAGE" -u)"
set_if_empty KONG_GID "$(docker run --rm --entrypoint id "$KONG_IMAGE" -g)"

# Kong 启动时 kong.yml 必须存在。先放一份空配置,manager 启动后会按数据库重新下发
# static 容器用另一个用户运行,所以 data/sites 要允许所有用户读取
mkdir -p data/kong data/sites data/postgres
docker run --rm --user 0 --entrypoint sh -v "$PWD/data/kong:/data" -v "$PWD/data/sites:/sites" "$KONG_IMAGE" -c '
  [ -s /data/kong.yml ] || echo "_format_version: \"3.0\"" > /data/kong.yml
  chown -R kong /data && chgrp -R "$(id -g kong)" /data && chmod 700 /data && chmod 600 /data/kong.yml
  chown kong /sites && chgrp "$(id -g kong)" /sites && chmod 755 /sites'

# 先构建,失败时正在运行的网关不受影响
docker compose build manager || die "manager 构建失败,原因见上面的输出"
if web_enabled; then
  subnet=$(env_value CONTROL_SUBNET)
  [[ -n $(env_value WEB_IP) || ${subnet:-172.30.0.0/24} == 172.30.0.0/24 ]] ||
    die "修改过 CONTROL_SUBNET,启用管理前端时还要在 .env 里设置 WEB_IP:新网段里的一个 IP,不能在 CONTROL_IP_RANGE 里"
  docker compose pull admin-web ||
    die "无法下载管理前端的镜像。请检查网络和 .env 里的 WEB_IMAGE、WEB_VERSION;镜像不公开时,先运行 docker login"
fi

# 从 0.1.1 或更早版本升级:容器、网络和数据库的位置都变了。旧卷保留不删
if old_database_pending; then
  echo "从旧版本升级:停止旧容器,把数据库复制到 data/postgres……"
  set_if_empty GATEWAY_NET gateway-net # 沿用原来的网络,已接入的后端容器不用改
  docker compose rm --stop --force
  for n in control-net db-net; do # 与新网络的网段相同,不删除就不能创建新网络
    if docker network inspect "$(old_project)_$n" >/dev/null 2>&1; then docker network rm "$(old_project)_$n" >/dev/null; fi
  done
  # 先复制到临时目录,中途失败时可以重新运行
  docker run --rm --user 0 --entrypoint sh -v "$(old_project)_pg-data:/old:ro" -v "$PWD/data:/data" "$KONG_IMAGE" -ec '
    rm -rf /data/.postgres-copy
    cp -a /old /data/.postgres-copy
    rmdir /data/postgres
    mv /data/.postgres-copy /data/postgres'
fi

if ! docker compose up -d --wait --wait-timeout 300; then
  docker compose ps -a
  docker compose logs --tail 40
  die "启动失败,原因见上面的日志"
fi
docker compose exec -T static nginx -t </dev/null || die "deploy/dev/nginx/default.conf 有错误"
docker compose exec -T static nginx -s reload </dev/null
docker compose ps
echo
echo "安装完成。管理员 API Key 在 deploy/dev/.env 的 GATEWAY_ADMIN_KEY,运行 ./scripts/smoke.sh 可以检查完整流程。"
grep -q '^ACME_TERMS_AGREED=true' .env || echo "证书签发还没有启用,启用方法见 docs/operations.md 的“证书”一节。"
