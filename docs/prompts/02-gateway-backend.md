# 提示词二:gateway 仓库的配套修改

> **给谁用**:Claude Code、Codex 这类能读写仓库的编码 Agent。
>
> **怎么用**:在 `fairylandfuture-gateway` 仓库里打开 Agent,把分隔线以下的内容整段粘贴。**先完成这一份,再执行[提示词三](03-admin-ui-frontend.md)**:前端要用到这里确定的路由和接口。

---

管理前端要从 manager 里分出去,做成单独的 React 项目(仓库 `FairylandTech/fairylandfuture-gateway-ui`)。请在本仓库完成它需要的三项配套修改。

有不明确的地方直接问我,不要猜测。

## 开始之前

先阅读这些文件,了解现状和约定:

- `AGENTS.md`、`README.md` 的“开发”一节(DDD 分层、包的划分、`ArchitectureTest` 检查的约定)
- `docs/api.md`、`docs/operations.md` 的“管理域名”和“单独部署的管理前端”两节
- `gateway-manager/src/main/java/com/fairylandfuture/gateway/infrastructure/port/kong/KongConfigRenderer.java` 的 `addAdminServices`、`acmeChallenge`
- `gateway-manager/src/main/java/com/fairylandfuture/gateway/interfaces/web/security/AccessInterceptor.java`
- `scripts/cert-test.sh` 里与管理域名、管理前端有关的检查

工作区里可能有我没有提交的修改(例如 `docs/plugin-design.md`)。不要覆盖它们,也不要顺带提交。

## 一、管理域名的页面改为从根路径提供

### 现状

启用 `GATEWAY_WEB_URL` 后,`admin-page` 路由只把管理域名的 `/`(正则 `~/$`,只匹配首页)和 `/ui/` 转给前端,其他路径返回 404。

### 目标

前端的地址定为:英文在根路径,中文加 `/zh-CN` 前缀,静态资源在 `/assets/`。

```text
https://管理域名/            https://管理域名/zh-CN
https://管理域名/sites       https://管理域名/zh-CN/sites
https://管理域名/sites/12    https://管理域名/zh-CN/sites/12
```

所以启用 `GATEWAY_WEB_URL` 后,管理域名按下表转发:

| 路径 | 转给 |
|---|---|
| `/api/` | manager。只接受 HTTPS,HTTP 返回 426,不跳转 |
| `/ui/docs`、`/ui/api-docs`、`/ui/swagger-ui/` | manager,API 文档 |
| `/.well-known/acme-challenge/` | manager,证书验证,HTTP 也要能访问 |
| 其他所有路径 | 前端(`GATEWAY_WEB_URL`) |

### 必须保持不变

- 管理域名没有证书之前不开放。
- 没有设置 `GATEWAY_WEB_URL` 时,只开放 `/api/` 和 API 文档,其他路径返回 404。此时生成的 Kong 配置要与修改前完全相同,避免无关的网关升级后重新下发。
- 用 HTTP 打开页面时跳转到 HTTPS(308)。
- `GATEWAY_ADMIN_ALLOW` 对页面同样有效。
- `/api/` 不经过前端容器,直接转给 manager。
- 前端的 Service 只重试 1 次。
- 服务名 `admin-web`,以及 `GATEWAY_WEB_URL`、`WEB_IMAGE`、`WEB_VERSION`、`WEB_PORT`、`WEB_IP` 这些名称都不改,已有的 `.env` 不用修改。

### 需要确认的地方

Kong 3.9.5 里,前缀 `/` 与更长的前缀、与 `acme-challenge` 路由之间的优先顺序,要用 `scripts/cert-test.sh` 实际验证,不能只凭推断。

### 同步修改

- `KongConfigRendererTest` 里 `admin-page` 的预期。
- `scripts/cert-test.sh`:现在的检查是 `/ui/assets/a.js` 转给前端,`/healthz`、`/ui`、`/index.html`、`/other` 返回 404。改为检查:
  - `/`、`/sites`、`/zh-CN/sites/1`、`/assets/a.js?v=1`、`/index.html`、`/other` 转给前端,查询参数保留;
  - `/api/v1/me` 没有密钥时由 manager 返回 401,启用期间没有任何 `/api/` 请求发到前端;
  - `/ui/docs`、`/ui/api-docs`、`/ui/api-docs/swagger-config`、`/ui/swagger-ui/index.html` 仍由 manager 处理;
  - 用 HTTP 打开页面跳转到 HTTPS,用 HTTP 调用 API 返回 426;
  - 不在 `GATEWAY_ADMIN_ALLOW` 里的 IP 打开页面得到 403;
  - 管理域名的证书仍然可以签发和续期。
- `docs/operations.md`:“单独部署的管理前端”一节的路径表、“管理域名”一节的说明;新增一段升级说明,写明启用了管理前端的网关升级后会重新下发一次 Kong 配置,网站不中断。
- `README.md` 里对应的描述,以及 `KongConfigRenderer`、`AdminHost` 的注释。

## 二、前端的默认镜像改名

前端镜像的名称定为 `ghcr.io/fairylandtech/fairylandfuture/fairylandfuture-gateway-ui`,与 manager 镜像的命名方式一致。

- `docker-compose.yml` 和 `deploy/prod/docker-compose.yml` 里 `admin-web` 的默认镜像现在是 `ghcr.io/fairylandtech/fairyland-gateway-web`,改成上面的名称。
- 检查两个 `.env.example`、`docs/operations.md`、`README.md` 里有没有提到旧名称或需要补充说明的地方。
- 文档里“管理页面正在开发”这类说法先不要改。等前端镜像发布、并且我确认可用后再改,到时我会告诉你。

## 三、为总览和全局搜索新增只读接口

前端要新增总览仪表盘和全局搜索。现有接口不够用:

- 没有汇总数据。统计证书状态要逐个站点调用 `GET /api/v1/sites/{id}/certificates`。
- 没有跨站点的证书列表,不能直接列出“需要处理的证书”。
- 没有搜索接口。`GET /api/v1/sites` 一次返回全部站点,每个站点带全部域名(最多 10000 个),站点多时列表和搜索都很重。

### 工作方式

**先写出接口设计给我确认,确认后再实现。** 设计要包括:路径、参数、返回内容、权限、错误码、会用到的查询和索引。

### 建议的接口

下面是建议,你可以提出更好的方案:

1. `GET /api/v1/overview`:当前用户可见范围内的汇总。站点数、域名数、后端数,以及证书按状态的数量(`ACTIVE`、`PENDING`、`FAILED`、`EXPIRED`,另外单独给出“状态是 `ACTIVE` 但最近一次续期失败”的数量)。
2. `GET /api/v1/certificates`:跨站点的证书列表。每项除了现有的证书字段,还带上站点的编号和名称。可以按状态筛选,可以只看需要处理的(`FAILED`、`EXPIRED`,或 `lastError` 有值),可以按域名搜索。分页方式与 `GET /api/v1/audit-logs` 保持一致。
3. `GET /api/v1/search?q=`:按关键字搜索,结果分组返回,每组有数量上限。站点按名称、域名、`externalRef` 匹配;后端按名称、地址匹配;用户按用户名匹配,只有管理员能看到这一组。
4. 站点列表的负担:评估要不要给 `GET /api/v1/sites` 增加可选参数,让列表只返回域名数量和前几个域名。**现有的默认返回格式不能变**,旧的调用方不受影响。

### 要求

- **只读。** 不经过 `ConfigPublisher`,不加变更锁,不修改任何数据。
- **权限。** 管理员看到全部;普通用户只能看到自己的站点和证书,搜索结果里不能出现别人的站点、域名和用户。`AccessInterceptor` 默认拒绝新接口,要明确放行,并在应用层按所有者过滤。在 `AccessTest` 里覆盖:普通用户拿不到别人的数据。
- **分层。** 遵守现有的 DDD 分层和命名(`XxxController`、`XxxResponse`、`XxxServiceApplication`、`XxxResult`、仓储接口和实现),通过 `ArchitectureTest`,不使用 `record`。
- **性能。** 汇总和搜索在数据库里完成,不要把全部域名读进内存。按 1000 个站点、每个站点 1000 个域名的规模考虑,说明每个接口执行的查询。需要索引时,按 README 的约定在 `schema.sql` 末尾添加可重复执行的语句,并把第一行的版本加 1。
- **搜索。** 关键字去掉首尾空格,限制长度;用户输入的 `%` 和 `_` 要转义;大小写不敏感。
- **文档。** 接口和字段的说明写在 controller 和 payload 的注解里,通过 `OpenApiTest`。更新 `docs/api.md` 的“接口列表”和“用户和权限”。
- **测试。** 每个接口都有测试:返回内容、筛选、分页、权限、空数据。
- **兼容。** 不改变现有接口的路径、参数和返回格式。

## 通用要求

- 从当前的开发分支新建分支,不要直接提交到 `main`。不要修改版本号,除非我要求。
- 三项修改分别提交,提交信息用中文,写法与现有的提交一致。按 `AGENTS.md` 的要求,提交信息里不写 `Co-Authored-By`。
- 提交前运行 `mvn test`,全部通过。第一项修改还要运行 `./scripts/cert-test.sh`;本机没有 Docker 时,告诉我没有运行,不要说成通过。
- 不做范围以外的改动:不修 `TODO.md` 里的缺陷,不重构无关的代码,不实现 `docs/plugin-design.md`。

## 完成后告诉我

1. 每项修改改了哪些文件,运行了哪些测试,结果如何。
2. 新接口的最终定义(以 `docs/api.md` 为准),前端会按它实现。
3. 没有验证的部分,以及需要我决定的事情。
