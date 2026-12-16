# 网关

Kong + Java 网关:调用 API 绑定域名并转发到后端。每个客户在自己的服务器上部署一套。

| 功能 | 状态 |
|---|---|
| 登记后端、添加反向代理域名 | 已完成 |
| Kong 拒绝或无响应时回滚,自动修复不一致 | 已完成 |
| 证书自动签发、续期和失败重试(HTTP 验证) | 已完成 |
| 导入已有证书、泛域名证书 | 未开始 |
| 静态站点上传发布、切换版本和回滚 | 已完成 |
| 备份、恢复和迁移到新服务器 | 已完成 |
| 多用户、API Key 管理、操作日志 | 已完成 |
| 从公网调用管理 API(管理域名) | 已完成 |

## 部署

服务器需要 Linux、Docker(带 Compose 插件)、`openssl`,`smoke.sh` 还需要 `curl`。

在本地上传(替换服务器地址):

```text
rsync -av --exclude target --exclude data --exclude .env ./ 用户@服务器:~/gateway/
```

在服务器上执行:

```text
cd ~/gateway
./install.sh
./smoke.sh       # 检查“调用 API → Kong 生效”
./cert-test.sh     # 检查证书签发和续期,不需要域名和公网
./migrate-test.sh  # 演练备份、删除、在新目录恢复
```

后两个会临时另起一套独立的网关,使用 18080、18443、18088 端口,不影响正在运行的网关,结束后自动删除。不要同时运行这两个。

- 运行过第一步的验证环境时,先在 `~/kong-poc` 执行 `docker compose --profile check down`,两者使用相同的网段。
- 80 或 443 被占用时,修改 `.env` 里的 `HTTP_PORT` 和 `HTTPS_PORT`,再运行一次 `install.sh`。
- 更新代码后重新上传,先运行 `./backup.sh`,再运行 `./install.sh`。`install.sh` 会保留已有的 `.env`,只补上新增的密钥。
- `.env` 里的 `GATEWAY_MASTER_KEY` 用来加密证书私钥,要另外备份,并与数据库备份分开保存。

## 静态站点

1. 新建带 `STATIC` 规则的站点,可以和 `PROXY` 规则一起使用:

   ```text
   POST /api/v1/sites
   {
     "name": "官网",
     "domains": ["www.example.com"],
     "rules": [
       { "path": "/",     "type": "STATIC", "spaFallback": true },
       { "path": "/api/", "type": "PROXY",  "upstream": "order-api" }
     ]
   }
   ```

2. 进入打包目录,压缩**里面的内容**,让 `index.html` 位于 zip 的根目录:

   ```text
   cd dist && zip -r ../dist.zip .
   ```

3. 上传后立即生效,不影响正在访问的用户:

   ```text
   curl -X POST http://127.0.0.1:8088/api/v1/sites/1/releases \
     -H "Authorization: Bearer <密钥>" -H "Content-Type: application/zip" --data-binary @dist.zip
   ```

4. 回滚:`POST /api/v1/sites/1/releases/{版本号}/activate`。

- `spaFallback` 为 `true` 时,找不到的路径返回 `index.html`,适合 Vue、React 等单页应用。默认为 `false`,返回 404。
- `/assets/` 下的文件缓存一年,文件名应带哈希(Vite 默认如此);其他文件每次都向服务器确认。
- `.env`、`.git` 等以点开头的文件不对外提供。
- 每个站点保留最近 5 个版本。zip 最大 200 MB,解压后最大 1 GB,最多 20,000 个文件,可在 `application.yml` 里调整。
- 文件保存在 `data/sites`,由 `backup.sh` 和数据库一起备份。

## 证书

证书签发默认关闭。启用步骤:

1. 把域名解析到服务器,并让公网能访问 80 和 443 端口。签发时 Let's Encrypt 固定访问 80 端口。
2. 阅读 [Let's Encrypt 服务条款](https://letsencrypt.org/repository/),同意后在 `.env` 中设置 `ACME_TERMS_AGREED=true`,再运行 `./install.sh`。
3. 查看状态:`GET /api/v1/sites/{id}/certificates`。此时使用测试环境,浏览器会提示证书不受信任,这是正常的。
4. 状态变为 `ACTIVE` 后,设置 `ACME_DIRECTORY=acme://letsencrypt.org` 并运行 `./install.sh`,所有证书会自动换成正式证书。

先用测试环境,是因为正式环境的失败次数和签发数量都有限制。

- 每个域名一张证书,签发后 HTTP 自动跳转到 HTTPS。站点设置 `"forceHttps": false` 时不跳转。
- 优先按证书机构建议的时间续期,没有建议时在剩余三分之一有效期时续期。续期失败时旧证书继续使用。
- 失败后依次等待 15 分钟、1 小时、6 小时、24 小时重试。修好问题后可以调用 `retry` 立即重试,但距离上次尝试要超过 15 分钟。

| 状态 | 含义 |
|---|---|
| `PENDING` | 等待签发 |
| `ACTIVE` | 证书有效。`lastError` 有值时表示最近一次续期失败 |
| `FAILED` | 从未签发成功,原因在 `lastError` |
| `EXPIRED` | 证书已过期且续期没有成功 |

## 使用

从公网调用 API 需要设置[管理域名](#管理域名)。没有设置时,API 只监听服务器本机的 8088,从自己的电脑调用要先建立隧道:

```text
ssh -L 8088:127.0.0.1:8088 用户@服务器
```

所有请求都要带 `Authorization: Bearer <API Key>`。内置管理员 `admin` 的密钥是 `.env` 里的 `GATEWAY_ADMIN_KEY`。

```text
POST /api/v1/upstreams
{ "name": "order-api", "targets": ["backend:8080"] }

POST /api/v1/sites
{
  "name": "订单接口",
  "domains": ["api.example.com"],
  "rules": [
    { "path": "/",   "type": "PROXY", "upstream": "order-api" },
    { "path": "/ws", "type": "PROXY", "upstream": "order-api", "websocket": true }
  ]
}
```

| 方法和路径 | 作用 |
|---|---|
| `GET` `POST /api/v1/upstreams`,`GET` `PUT` `DELETE /api/v1/upstreams/{id}` | 管理后端 |
| `GET` `POST /api/v1/sites`,`GET` `PUT` `DELETE /api/v1/sites/{id}` | 管理站点 |
| `GET` `POST /api/v1/sites/{id}/releases` | 版本列表、上传 zip 并发布 |
| `POST /api/v1/sites/{id}/releases/{版本号}/activate` | 切换到指定版本 |
| `GET /api/v1/sites/{id}/certificates` | 证书状态、到期时间、失败原因 |
| `POST /api/v1/sites/{id}/certificates/retry` | 立即重试失败的证书 |
| `GET /api/v1/me` | 当前用户 |
| `GET` `POST /api/v1/api-keys`,`DELETE /api/v1/api-keys/{id}` | 管理自己的密钥 |
| `GET` `POST /api/v1/users`,`GET` `PUT` `DELETE /api/v1/users/{id}` | 管理用户(管理员) |
| `GET` `POST /api/v1/users/{id}/api-keys` | 查看用户的密钥、为用户创建密钥(管理员) |
| `GET /api/v1/audit-logs?limit=100&before={id}` | 操作日志,新的在前(管理员) |
| `GET /api/v1/system/status` | Kong 能否连接、配置是否一致、证书签发和管理域名的状态(管理员) |
| `POST /api/v1/system/certificate/retry` | 立即重试管理域名的证书(管理员) |

| 状态码 | 含义 |
|---|---|
| `400` | JSON 格式错误或有不认识的字段 |
| `401` | 密钥缺失、错误、已过期,或用户已停用 |
| `403` | 需要管理员权限 |
| `404` | 不存在,或是他人的站点 |
| `409` | 与当前状态冲突,如域名已被占用、后端正在使用 |
| `413` | 上传的 zip 过大 |
| `422` | 内容不合法(包括 zip 的内容),或 Kong 校验未通过 |
| `503` | Kong 未响应,修改已回滚 |

后端容器要加入 `gateway-net` 网络,才能用容器名登记。

## 用户和权限

| | 管理员(`ADMIN`) | 普通用户(`USER`) |
|---|---|---|
| 站点、证书、发布版本 | 全部 | 只有自己的 |
| 后端 | 增、删、改、查 | 只能查看和使用 |
| API Key | 自己的,可以为他人创建、删除 | 自己的 |
| 用户、操作日志、系统状态 | 可以 | 不可以 |

添加用户分两步,完整的密钥只在创建时显示一次:

```text
POST /api/v1/users
{ "name": "alice", "role": "USER" }

POST /api/v1/users/2/api-keys
{ "name": "笔记本电脑", "expiresAt": "2027-12-31T00:00:00Z" }
```

- `expiresAt` 不传时不过期。临时密钥不能创建比自己有效期更长的密钥。
- 停用用户:`PUT /api/v1/users/2`,内容为 `{ "role": "USER", "enabled": false }`。他的全部密钥立即失效,站点继续运行。
- 转交站点:管理员修改站点时加上 `"owner": "用户名"`。名下没有站点的用户才能删除。
- 内置管理员 `admin` 不能停用或降级。更换它的密钥时,修改 `.env` 里的 `GATEWAY_ADMIN_KEY`,再运行 `./install.sh`。
- 操作日志记录所有修改操作,包括被拒绝的,不记录密钥。升级前已有的站点归 `admin` 所有。

## 管理域名

设置后,可以从公网用 `https://管理域名/api/v1/…` 调用 API。

1. 准备一个专用的域名,解析到服务器。它不能同时用于站点。
2. 按“证书”一节启用证书签发,并使用**正式环境**。测试环境的证书不受信任,调用方如果忽略证书错误,密钥可能被截获。
3. 在 `.env` 中设置,再运行 `./install.sh`:

   ```text
   GATEWAY_ADMIN_DOMAIN=gw.example.com
   GATEWAY_ADMIN_ALLOW=203.0.113.5,198.51.100.0/24
   ```

4. 在服务器上查看 `GET /api/v1/system/status` 的 `adminDomain`,证书状态变为 `ACTIVE` 后即可使用。

- 没有证书之前不开放。只转发 `/api/`,用 HTTP 调用时返回 426,不会跳转。**如果误用了 HTTP,密钥已经明文发出,应立即更换。**
- `GATEWAY_ADMIN_ALLOW` 不填时不限制来源 IP。调用方 IP 固定时建议填写,不在名单里的 IP 会得到 403。白名单不影响网站和证书签发。
- 日常调用建议为每个人创建单独的密钥,不要共用 `.env` 里的内置管理员密钥。
- 签发失败后可以调用 `POST /api/v1/system/certificate/retry` 重试,距离上次尝试要超过 15 分钟。
- 配置格式有错,或者域名已被站点使用时,manager 会拒绝启动,原因在 `docker compose logs manager`。已有网站不受影响。

## 备份和迁移

```text
./backup.sh            # 生成 backups/gateway-日期-时间.tar
./backup.sh --keep 7   # 同时只保留最近 7 份
```

- 包含数据库(站点、证书、账号)和静态文件。备份期间暂停 manager,管理 API 短暂不可用,网站访问不受影响。
- 不包含 `.env`。其中的 `GATEWAY_MASTER_KEY` 用来解密证书私钥,**没有它就不能恢复备份**。请把 `.env` 另外保存,不要和备份放在一起。
- 备份默认保存在本机,应再复制到其他机器。每天凌晨 3 点自动备份可以用 `crontab -e` 添加:

  ```text
  0 3 * * * cd ~/gateway && ./backup.sh --keep 7 >> backups/backup.log 2>&1
  ```

迁移到新服务器:

1. 旧服务器:运行 `./backup.sh`。之后不要再修改站点,否则新服务器上没有这些修改。
2. 把代码、备份文件和旧服务器的 `.env` 复制到新服务器的 `~/gateway`。需要时修改 `.env` 里的端口和网段。
3. 新服务器:运行 `./restore.sh backups/gateway-….tar`。不用先运行 `install.sh`。
4. 让后端在新服务器上可用:后端容器加入 `gateway-net`;后端地址有变化时,用 `PUT /api/v1/upstreams/{id}` 修改。
5. 修改 DNS 之前,按 `restore.sh` 最后显示的命令检查每个域名。原有证书可以直接使用,不会重新签发。
6. 把 DNS 改到新服务器,确认访问正常后再停掉旧服务器。

当前网关已有数据时,`restore.sh` 会拒绝执行。加上 `--replace` 后,会先自动备份再替换。恢复中途失败时,原有数据不变。

## 开发

需要 Java 25 和 Maven,不需要 Docker:测试使用内嵌的 Postgres,以及模拟的 Kong 和证书机构。

```bash
mvn -f manager/pom.xml test
```

| 位置 | 内容 |
|---|---|
| `manager/…/kong/ConfigPublisher.java` | 所有修改的入口:加锁、保存、下发、写 `kong.yml`、提交 |
| `manager/…/kong/KongConfigRenderer.java` | 由数据库内容生成 `kong.yml` |
| `manager/…/certificate/CertificateWorker.java` | 后台签发、续期和重试 |
| `manager/…/certificate/AcmeClient.java` | 与证书机构交互 |
| `manager/…/release/` | 静态文件的上传、解压和切换 |
| `static/default.conf` | 静态文件服务的 nginx 配置 |
| `manager/…/web/AccessInterceptor.java` | 普通用户的权限。新增接口默认只有管理员能访问 |
| `manager/…/user/`、`audit/` | 用户、API Key 和操作日志 |
| `manager/…/site/`、`upstream/` | 站点和后端的 API |
| `manager/src/main/resources/db/migration/` | 数据表。已发布的文件不要修改,改表结构时新增 `V6__…` |
