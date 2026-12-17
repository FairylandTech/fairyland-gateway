# API 使用说明

大部分操作也可以在[管理页面](operations.md#管理页面)里完成。

每个接口的参数和返回内容见 Swagger 文档,在管理页面右上角点击“API 文档”打开:

| 地址           | 内容                                                           |
|----------------|----------------------------------------------------------------|
| `/ui/docs`     | Swagger UI,点击 Authorize 填写 API Key 后可以直接调用接口      |
| `/ui/api-docs` | OpenAPI 3.1 的 JSON,可以导入 Postman、Apifox,或用来生成客户端 |

打开文档不需要密钥,调用接口需要。在文档里调用的是真实的网关,修改会立即生效。

## 调用方式

从公网调用 API 需要设置[管理域名](operations.md#管理域名)。没有设置时,API 只监听服务器本机的
8088,从自己的电脑调用要先建立隧道:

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

后端容器要加入 `fairyland-gateway-net` 网络,才能用容器名登记。也可以填写内网 IP 或域名。

## 返回格式

成功和出错使用相同的 JSON 格式:

```json
{
  "code": 201,
  "message": "成功",
  "data": { "id": 1, "name": "order-api", "targets": ["backend:8080"] },
  "traceId": "4bac66ceb4fc4ad8919d96eb2930409b"
}
```

- `code` 与 HTTP 状态码相同,含义见[状态码](#状态码)。
- `data` 是接口返回的内容,列表接口返回数组。出错时为 `null`,原因在 `message` 里。
- 删除成功时返回 `204`,没有内容。
- Kong 直接拒绝的请求不经过 manager,不是这个格式,例如用 HTTP 调用管理 API,或 IP 不在白名单里。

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
- 每个站点保留最近 5 个版本。zip 最大 200 MB,解压后最大 1 GB,最多 20,000
  个文件,可在 [application.yml](../gateway-manager/src/main/resources/application.yml) 里调整。
- 文件保存在 `data/sites`,由 `deploy/backup.sh` 和数据库一起备份。

## 读超时

Kong 把请求转发给后端后,默认最多等待 60 秒。后端需要更长时间才开始返回时,在 `PROXY` 规则上设置 `readTimeout`,单位是秒,范围是 1 到 3600:

```text
{ "path": "/api/upgrade/", "type": "PROXY", "upstream": "order-api", "readTimeout": 360 }
```

- 计算的是两次收到数据之间的间隔,不是总时长。持续有数据返回的下载不受影响。
- 超时后访客得到 `504`。
- **设置后,请求失败时不会自动重试。** 没有设置的规则使用 Kong 的默认值,最多重试 5 次,读超时也会重试(`POST` 和 `PATCH` 除外),后端可能重复执行同一个操作。不重试的代价是:有多个后端地址时,其中一个连接不上,请求会直接失败,不会换到另一个。
- `websocket` 为 `true` 时,默认值是 3600 秒。同时设置了 `readTimeout` 时,以 `readTimeout` 为准。
- 修改站点时没有传 `readTimeout`,会恢复为默认值。

## 访问控制

IP 黑白名单设在站点上,限流和密钥鉴权设在每条规则上,都可以不填:

```text
POST /api/v1/sites
{
  "name": "订单接口",
  "domains": ["api.example.com"],
  "ipAllow": ["203.0.113.0/24", "2001:db8::/32"],
  "ipDeny": ["203.0.113.9"],
  "rules": [
    { "path": "/",     "type": "STATIC" },
    { "path": "/api/", "type": "PROXY", "upstream": "order-api",
      "requireKey": true, "rateLimit": { "second": 10, "minute": 300 } }
  ]
}
```

修改站点时要提交全部内容。**没有传的访问控制设置会被取消**,不是保持不变。

访客的请求被拒绝时,由 Kong 直接返回:

| 状态码 | 原因                                                             |
|--------|------------------------------------------------------------------|
| `401`  | 没有带访问密钥,或密钥不正确                                      |
| `403`  | IP 不允许访问,或访问密钥属于其他站点                             |
| `426`  | 用 HTTP 访问需要密钥的规则。不会跳转,密钥已经明文发出,应立即更换 |
| `429`  | 超过限流次数                                                     |

### IP 黑白名单

- 填写 IP 或网段,支持 IPv4 和 IPv6,每个名单最多 200 个。
- `ipAllow` 不为空时,只有名单里的 IP 可以访问。同时在两个名单里的 IP 不能访问。
- 判断的是直接连接 Kong 的 IP。网关前面还有 CDN 或其他代理时,看到的是代理的 IP,不要使用这个功能。
- 不影响证书签发。

### 限流

- `second`、`minute`、`hour` 至少设置一个,较长时间的次数不能小于较短时间的。
- 每条规则单独计数。`requireKey` 为 `true` 的规则按访问密钥计数,其他规则按访客 IP 计数,同样不适合放在 CDN 后面使用。
- 计数保存在 Kong 的内存里,重启 Kong 后清零。
- 响应头 `RateLimit-Limit`、`RateLimit-Remaining` 和 `RateLimit-Reset` 是剩余次数等信息。

### 访问密钥

`requireKey` 只用于 `PROXY` 规则。为每个调用方创建一个密钥,完整的密钥只在创建时返回一次:

```text
POST /api/v1/sites/1/keys
{ "name": "手机客户端" }
```

调用方在请求头里带上它:

```text
curl https://api.example.com/api/orders -H "X-API-Key: gsk_…"
```

- 访问密钥只能访问所属的站点,不能调用管理 API。管理 API 的密钥(`gwk_` 开头)也不能用来访问站点。
- 删除后立即失效。不支持过期时间。
- 后端看不到密钥。请求头 `X-Consumer-Username` 是 `site-站点编号-key-密钥编号`,可以用来区分调用方。其他规则的访客可以伪造这个请求头,不要在没有 `requireKey` 的规则里使用它。
- 还没有签发证书的域名也接受 HTTP,此时密钥会明文传输,应等证书状态变为 `ACTIVE` 后再使用。站点的 `forceHttps` 为 `false` 时,始终接受 HTTP。
- 跨域的网页不能使用:浏览器的预检请求不带密钥,会得到 401。写在网页里的密钥也会被所有访客看到。

## 用户和权限

|                          | 管理员(`ADMIN`)             | 普通用户(`USER`) |
|--------------------------|-----------------------------|------------------|
| 站点、证书、发布版本、访问密钥 | 全部                  | 只有自己的       |
| 后端                     | 增、删、改、查              | 只能查看和使用   |
| API Key                  | 自己的,可以为他人创建、删除 | 自己的           |
| 用户、操作日志、系统状态 | 可以                        | 不可以           |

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
- 内置管理员 `admin` 不能停用或降级。更换它的密钥时,修改 `.env` 里的 `GATEWAY_ADMIN_KEY`,再运行 `./deploy/install.sh`。
- 操作日志记录所有修改操作,包括被拒绝的,不记录密钥。升级前已有的站点归 `admin` 所有。

## 接口列表

| 方法和路径                                                                 | 作用                                                          |
|----------------------------------------------------------------------------|---------------------------------------------------------------|
| `GET` `POST /api/v1/upstreams`,`GET` `PUT` `DELETE /api/v1/upstreams/{id}` | 管理后端                                                      |
| `GET` `POST /api/v1/sites`,`GET` `PUT` `DELETE /api/v1/sites/{id}`         | 管理站点                                                      |
| `GET` `POST /api/v1/sites/{id}/releases`                                   | 版本列表、上传 zip 并发布                                     |
| `POST /api/v1/sites/{id}/releases/{版本号}/activate`                       | 切换到指定版本                                                |
| `GET /api/v1/sites/{id}/certificates`                                      | 证书状态、到期时间、失败原因                                  |
| `POST /api/v1/sites/{id}/certificates/retry`                               | 立即重试失败的证书                                            |
| `GET` `POST /api/v1/sites/{id}/keys`,`DELETE /api/v1/sites/{id}/keys/{密钥编号}` | 管理站点的访问密钥                                  |
| `GET /api/v1/me`                                                           | 当前用户                                                      |
| `GET` `POST /api/v1/api-keys`,`DELETE /api/v1/api-keys/{id}`               | 管理自己的密钥                                                |
| `GET` `POST /api/v1/users`,`GET` `PUT` `DELETE /api/v1/users/{id}`         | 管理用户(管理员)                                              |
| `GET` `POST /api/v1/users/{id}/api-keys`                                   | 查看用户的密钥、为用户创建密钥(管理员)                        |
| `GET /api/v1/audit-logs?limit=100&before={id}`                             | 操作日志,新的在前(管理员)                                     |
| `GET /api/v1/system/status`                                                | Kong 能否连接、配置是否一致、证书签发和管理域名的状态(管理员) |
| `POST /api/v1/system/certificate/retry`                                    | 立即重试管理域名的证书(管理员)                                |

### 状态码

| 状态码 | 含义                                           |
|--------|------------------------------------------------|
| `400`  | JSON 格式错误或有不认识的字段                  |
| `401`  | 密钥缺失、错误、已过期,或用户已停用            |
| `403`  | 需要管理员权限                                 |
| `404`  | 不存在,或是他人的站点                          |
| `409`  | 与当前状态冲突,如域名已被占用、后端正在使用    |
| `413`  | 上传的 zip 过大                                |
| `422`  | 内容不合法(包括 zip 的内容),或 Kong 校验未通过 |
| `500`  | 内部错误。用返回的 `traceId` 查 manager 日志   |
| `503`  | Kong 未响应,修改已回滚                         |

每个响应都带有 `X-Trace-Id`,用法见[日志](operations.md#日志)。
