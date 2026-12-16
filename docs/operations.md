# 部署和运维

## 安装

服务器需要 Linux、Docker(带 Compose 插件)、`openssl` 和 `curl`。在项目目录里执行:

```bash
./install.sh
```

它会生成 `.env`(包括随机的密码和密钥),然后启动全部容器。可以重复执行,不会覆盖已有的 `.env` 和数据。

- 80 或 443 被占用时,修改 `.env` 里的 `HTTP_PORT` 和 `HTTPS_PORT`,再运行一次。
- 提示网段冲突(`Pool overlaps`)时,把 `.env` 里的 `CONTROL_SUBNET`、`CONTROL_IP_RANGE`、`KONG_ADMIN_IP` 三项一起改掉。
- `.env` 里的 `GATEWAY_MASTER_KEY` 用来加密证书私钥,要另外备份,并与数据库备份分开保存。

## 检查

| 脚本 | 检查内容 |
|---|---|
| `./smoke.sh` | 在已安装的网关上临时添加并删除一个站点,检查 API、Kong、静态文件和权限 |
| `./cert-test.sh` | 证书签发、续期和管理域名。使用测试证书机构 Pebble,不需要域名和公网 |
| `./migrate-test.sh` | 演练备份、删除、在新目录恢复 |

后两个会临时另起一套独立的网关,使用 18080、18443、18088 端口,不影响正在运行的网关,结束后自动删除。不要同时运行这两个。

## 更新

```bash
./backup.sh
git pull
./install.sh
```

只更新 manager 时网站访问不中断;Kong 的镜像或设置有变化时会短暂中断。数据表会自动升级,不能直接退回旧版本;需要退回时,用更新前的备份恢复。

## 证书

证书签发默认关闭。启用步骤:

1. 把域名解析到服务器,并让公网能访问 80 和 443 端口。签发时 Let's Encrypt 固定访问 80 端口。
2. 阅读 [Let's Encrypt 服务条款](https://letsencrypt.org/repository/),同意后在 `.env` 中设置 `ACME_TERMS_AGREED=true`,再运行 `./install.sh`。
3. 查看[状态](api.md#接口列表):`GET /api/v1/sites/{id}/certificates`。此时使用测试环境,浏览器会提示证书不受信任,这是正常的。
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

## 管理域名

设置后,可以从公网用 `https://管理域名/api/v1/…` 调用 API。

1. 准备一个专用的域名,解析到服务器。它不能同时用于站点。
2. 按[证书](#证书)一节启用证书签发,并使用**正式环境**。测试环境的证书不受信任,调用方如果忽略证书错误,密钥可能被截获。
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
  0 3 * * * cd /path/to/fairyland-gateway && ./backup.sh --keep 7 >> backups/backup.log 2>&1
  ```

迁移到新服务器:

1. 旧服务器:运行 `./backup.sh`。之后不要再修改站点,否则新服务器上没有这些修改。
2. 把代码、备份文件和旧服务器的 `.env` 复制到新服务器的同一个目录。需要时修改 `.env` 里的端口和网段。
3. 新服务器:运行 `./restore.sh backups/gateway-….tar`。不用先运行 `install.sh`。
4. 让后端在新服务器上可用:后端容器加入 `gateway-net`;后端地址有变化时,用 `PUT /api/v1/upstreams/{id}` 修改。
5. 修改 DNS 之前,按 `restore.sh` 最后显示的命令检查每个域名。原有证书可以直接使用,不会重新签发。
6. 把 DNS 改到新服务器,确认访问正常后再停掉旧服务器。

当前网关已有数据时,`restore.sh` 会拒绝执行。加上 `--replace` 后,会先自动备份再替换。恢复中途失败时,原有数据不变。
