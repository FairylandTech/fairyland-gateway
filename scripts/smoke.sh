#!/usr/bin/env bash
# 在服务器上检查“调用 API → Kong 生效”的完整流程。会临时添加并删除 smoke-test.example 站点。
set -uo pipefail
cd "$(dirname "$0")/.." # 项目根目录
[[ -f .env ]] || { echo "请先运行 ./deploy/install.sh" >&2; exit 1; }
. ./scripts/lib-test.sh

DOMAIN=smoke-test.example
BACKEND=gateway-smoke-backend
SITE_ID=; UPSTREAM_ID=; USER_ID=
ZIP=$(mktemp)
# 两个版本的测试网页:index.html、assets/app.js,第一个版本还有一个不应该对外提供的 .env
ZIP_1=UEsDBBQAAAAIAG8ckF2KjIZ8EgAAABAAAAAKAAAAaW5kZXguaHRtbCvOzc9OVShKzUlNLE7VNeQCAFBLAwQUAAAACABvHJBdnKw3egcAAAAFAAAADQAAAGFzc2V0cy9hcHAuanPLKtY15AIAUEsDBBQAAAAIAG8ckF1ebMDmCQAAAAcAAAAEAAAALmVudgt2dQ5yDeECAFBLAQIUAxQAAAAIAG8ckF2KjIZ8EgAAABAAAAAKAAAAAAAAAAAAAACAAQAAAABpbmRleC5odG1sUEsBAhQDFAAAAAgAbxyQXZysN3oHAAAABQAAAA0AAAAAAAAAAAAAAIABOgAAAGFzc2V0cy9hcHAuanNQSwECFAMUAAAACABvHJBdXmzA5gkAAAAHAAAABAAAAAAAAAAAAAAAgAFsAAAALmVudlBLBQYAAAAAAwADAKUAAACXAAAAAAA=
ZIP_2=UEsDBBQAAAAIAG8ckF1J36tXEgAAABAAAAAKAAAAaW5kZXguaHRtbCvOzc9OVShKzUlNLE7VNeICAFBLAwQUAAAACABvHJBdX/8aUQcAAAAFAAAADQAAAGFzc2V0cy9hcHAuanPLKtY14gIAUEsBAhQDFAAAAAgAbxyQXUnfq1cSAAAAEAAAAAoAAAAAAAAAAAAAAIABAAAAAGluZGV4Lmh0bWxQSwECFAMUAAAACABvHJBdX/8aUQcAAAAFAAAADQAAAAAAAAAAAAAAgAE6AAAAYXNzZXRzL2FwcC5qc1BLBQYAAAAAAgACAHMAAABsAAAAAAA=

site() { curl -sS -m 10 -H "Host: $DOMAIN" -w ' HTTP=%{http_code}' "http://127.0.0.1:${HTTP_PORT:-80}${1:-/}" 2>&1; }
wait_site() { # 等待最多 20 秒,直到响应包含指定内容
  local i body
  for i in {1..40}; do body=$(site); [[ $body == *"$1"* ]] && break; sleep 0.5; done
  echo "$body"
}
upload() { base64 -d <<<"$1" > "$ZIP" && api POST "/sites/$SITE_ID/releases" "@$ZIP"; }
cleanup() {
  rm -f "$ZIP"
  [[ -n $SITE_ID ]] && api DELETE "/sites/$SITE_ID" >/dev/null
  [[ -n $UPSTREAM_ID ]] && api DELETE "/upstreams/$UPSTREAM_ID" >/dev/null
  [[ -n $USER_ID ]] && api DELETE "/users/$USER_ID" >/dev/null
  docker rm -f "$BACKEND" >/dev/null 2>&1
}
trap cleanup EXIT

docker rm -f "$BACKEND" >/dev/null 2>&1
docker run -d --name "$BACKEND" --network "${GATEWAY_NET:-fairyland-gateway-net}" nginx:stable >/dev/null || exit 1

check "没有密钥时拒绝访问" "$(curl -sS -o /dev/null -w '%{http_code}' "$API/sites")" 401
check "Kong 可以连接" "$(api GET /system/status)" '"kongReachable":true'

r=$(api POST /upstreams "{\"name\":\"smoke-test\",\"targets\":[\"$BACKEND:80\"]}"); UPSTREAM_ID=$(id_of "$r")
check "登记后端" "$r" HTTP=201
r=$(api POST /sites "{\"name\":\"smoke-test\",\"domains\":[\"$DOMAIN\"],\"rules\":[{\"path\":\"/\",\"type\":\"PROXY\",\"upstream\":\"smoke-test\"}]}"); SITE_ID=$(id_of "$r")
check "添加反向代理域名" "$r" HTTP=201
check "域名可以访问" "$(wait_site 'Welcome to nginx')" "Welcome to nginx"
check "重复的域名被拒绝" "$(api POST /sites "{\"name\":\"dup\",\"domains\":[\"$DOMAIN\"],\"rules\":[{\"path\":\"/\",\"type\":\"PROXY\",\"upstream\":\"smoke-test\"}]}")" HTTP=409
check "配置一致" "$(api GET /system/status)" '"inSync":true'

r=$(api POST /users '{"name":"smoke-test","role":"USER"}'); USER_ID=$(id_of "$r")
check "新建普通用户" "$r" HTTP=201
USER_KEY=$(api POST "/users/$USER_ID/api-keys" '{"name":"smoke-test"}' | sed -n 's/.*"key":"\([^"]*\)".*/\1/p')
check "新用户可以登录" "$(API_KEY=$USER_KEY api GET /me)" '"name":"smoke-test"'
check "看不到他人的站点" "$(API_KEY=$USER_KEY api GET "/sites/$SITE_ID")" HTTP=404
check "不能执行管理员的操作" "$(API_KEY=$USER_KEY api DELETE "/upstreams/$UPSTREAM_ID")" HTTP=403
r=$(api DELETE "/users/$USER_ID"); check "删除用户" "$r" HTTP=204; [[ $r == *HTTP=204* ]] && USER_ID=
check "删除后密钥失效" "$(API_KEY=$USER_KEY api GET /me)" HTTP=401
check "操作日志有记录" "$(api GET '/audit-logs?limit=5')" '"detail":"用户 smoke-test"'

docker compose up -d --force-recreate --no-deps --wait kong >/dev/null 2>&1
check "重建 Kong 后从 kong.yml 恢复" "$(wait_site 'Welcome to nginx')" "Welcome to nginx"

r=$(api PUT "/sites/$SITE_ID" "{\"name\":\"smoke-test\",\"domains\":[\"$DOMAIN\"],\"rules\":[{\"path\":\"/\",\"type\":\"STATIC\",\"spaFallback\":true},{\"path\":\"/proxy/\",\"type\":\"PROXY\",\"upstream\":\"smoke-test\"}]}")
check "改为静态站点" "$r" HTTP=200
check "上传 zip 并发布" "$(upload "$ZIP_1")" HTTP=201
check "网页可以访问" "$(wait_site 'smoke release-1')" "smoke release-1"
check "找不到路径时返回 index.html" "$(site /deep/link)" "smoke release-1"
check "assets 里的文件可以访问" "$(site /assets/app.js)" "js-1"
check "assets 缺失时返回 404" "$(site /assets/none.js)" HTTP=404
check "不提供 .env 等隐藏文件" "$(site /.env)" HTTP=404
check "发布新版本后立即生效" "$(upload "$ZIP_2" >/dev/null; site)" "smoke release-2"
check "回滚后立即生效" "$(api POST "/sites/$SITE_ID/releases/1/activate" >/dev/null; site)" "smoke release-1"

r=$(api DELETE "/sites/$SITE_ID"); check "删除站点" "$r" HTTP=204; [[ $r == *HTTP=204* ]] && SITE_ID=
check "删除后域名不再可用" "$(wait_site HTTP=404)" HTTP=404

if (( FAILED )); then echo "有失败项。日志:docker compose logs --tail 100 manager kong static"; exit 1; fi
echo "全部通过"
