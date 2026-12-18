# Kong 插件注册与配置继承设计

**状态:设计提案(方案 C),尚未实现。** 本文的表、接口和页面是目标设计。当前可用功能见 [API 使用说明](api.md#访问控制)。

管理员可以为这套网关的业务站点设置默认插件,站点所有者可以为站点或某条路径设置例外。
manager 负责计算每条规则最终使用的配置,Kong 负责执行。保留 Postgres 作为唯一数据源,继续使用 `kong:3.9.5` 开源版、DB-less 模式和整份配置下发。

## 1. 为什么由 manager 计算继承

现在 `SiteDomain` 保存 IP 黑白名单,`SiteRule` 保存限流和密钥鉴权设置。
`KongConfigRenderer.plugins()` 把它们转换成 `ip-restriction`、`rate-limiting`、`key-auth` 和 `acl`。
每增加一种插件,都要考虑是否修改站点表、规则表、站点接口和管理页面。

Kong 按匹配的作用域选择同名插件配置,不会把多层配置逐字段合并,也没有本项目的“站点”实体。
一条业务规则通常对应一个 Kong Service,每个域名各有一条 Route。静态路径还可能生成一个补斜杠的跳转 Service。
把站点插件直接放到某一个 Service 会漏掉其他路径;把网关默认插件写到 Kong 顶层又会影响管理接口和证书验证。

因此只在数据库里保存用户明确设置的内容,不把上级默认值复制到下级。发布时按规则解析,把结果写到对应的业务 Service。
**全局指本套网关里的业务站点,不是 Kong 的全局插件。** 不开放原始 `kong.yml`、任意插件安装或 Kong Admin API。
首期不增加域名、Consumer 或跨网关的继承层级。

## 2. 继承规则

每个插件独立计算。路径之间没有父子关系,例如 `/api/orders` 不继承 `/api` 的插件,两条规则都直接继承站点。

| 当前层设置 | 存储方式 | 行为 |
|---|---|---|
| 继承 `INHERIT` | 无记录 | 继续查找上级;全局也没有配置时不启用 |
| 覆盖 `OVERRIDE` | 保存完整的业务配置 | 替换上级同名配置,不合并对象或数组 |
| 禁用 `DISABLED` | 保存禁用记录,`config` 为 SQL `NULL` | 停止向上查找,不生成插件 |

全局只允许 `OVERRIDE` 或删除。删除任一层的记录表示恢复继承,不是禁用。站点禁用后,规则仍可显式覆盖并重新启用。
插件定义中的默认值只用于填写和校验本次覆盖,不会自动启用插件。

以限流为例,全局设置每秒 100 次、每分钟 3000 次,站点只设置每秒 50 次:

| 路径规则 | 规则设置 | 最终结果 | 来源 |
|---|---|---|---|
| `/api/` | 覆盖为每秒 10 次 | 每秒 10 次,无分钟上限 | `RULE` |
| `/orders/` | 继承 | 每秒 50 次,无分钟上限 | `SITE` |
| `/public/` | 禁用 | 不限流 | `RULE` |

删除站点限流后,只有 `/orders/` 变为每秒 100 次、每分钟 3000 次。删除 `/public/` 的禁用记录后,它也继承全局限流。
**继承的是限额,不是共享计数器。** 保持每条规则独立计数,不为每个域名重复挂载插件。站点总额度是另一项需求。

### 强制策略与解析顺序

只有管理员能在全局配置上设置 `enforced: true`。强制表示使用指定的整份配置,不是取各层中看起来更严格的值。
例如强制每秒 100 次会替换原来每秒 10 次的规则,管理页面必须在提交前提示这类变化。

1. 根据插件定义判断是否适用于当前规则类型。不适用的上级配置不参与计算;直接给不适用的规则写配置返回 `422`。
2. 有适用的全局强制配置时直接采用。保留已有下级记录并标为被覆盖,拒绝下级对该插件的新增、修改和删除。解除强制后重新计算,原来的例外恢复生效。
3. 否则按 `RULE → SITE → GLOBAL` 查找第一条记录,包括禁用记录。没有记录时返回未启用、来源 `NONE`。
4. 所有插件选定后再计算依赖和派生参数。任何冲突或无效配置都拒绝整次变更,不静默跳过,不回退到上级。

预览、实际发布、启动恢复和定时校准必须使用同一个 `PluginResolver`。解析结果包含插件名、生效状态、来源、是否强制和生效配置,不回写成下级记录。

## 3. 插件注册与渲染

插件注册表随 manager 版本发布。每个定义声明业务名称、展示名称、配置结构、默认值、可用层级、适用规则类型、权限和校验规则。
Kong 适配器为已注册的名称绑定渲染器。普通插件按允许的字段映射,有联动关系的插件使用专用渲染器。
新增插件不需要给 `sites` 或 `site_rules` 增加业务列。

| 业务插件 | 适用规则 | 用户可配置内容 | manager 负责的内容 |
|---|---|---|---|
| `ip-restriction` | `PROXY`、`STATIC` | `allow`、`deny` | 复用 `IpAccess` 校验,跳转服务也应用最终 IP 限制 |
| `key-auth` | 仅 `PROXY` | 启用时传 `{}` | 固定 `X-API-Key`、禁止查询参数、隐藏凭据,同时生成站点专属 `acl` |
| `rate-limiting` | `PROXY`、`STATIC` | `second`、`minute`、`hour` | 复用 `RateLimit` 校验,固定 `policy=local`,按最终鉴权状态选择计数方式 |
| `cors` | `PROXY`、`STATIC` | 允许的来源、方法和请求头等 | 校验来源与凭据选项,验证与鉴权组合时的预检行为 |
| `request-size-limiting` | `PROXY`、`STATIC` | 请求体大小上限 | 限制单位和取值范围,不影响管理 API 上传 |

前三项先迁移现有能力,后两项在目标镜像上验证后开放。`acl` 是 `key-auth` 的内部依赖,不是可单独编辑的插件。
后续按需引入请求改写、响应改写和监控等插件,逐个确认开源镜像支持、DB-less 兼容性、权限和作用域,不自动开放 Kong 已安装的全部插件。

渲染时还要保持以下行为:

- 继承来的鉴权与本地鉴权完全相同。访问密钥仍由站点密钥接口管理,每个密钥对应一个 Consumer,只允许所属站点的组。没有密钥时不自动关闭鉴权。
- 限流按最终鉴权状态选择 `consumer` 或 `ip`。已签发证书且强制 HTTPS 时,需要密钥的规则对 HTTP 返回 `426`,其他规则返回 `308`。不能只改 `plugins()` 而遗漏 `route()`。
- 补斜杠跳转 Service 只继承 IP 限制,不重复计入业务限流。`acme-challenge` 和 `admin-api` 保留独立配置,管理域名原有 IP 白名单不变。
- 同一 Service 上同名插件最多生成一次。固定插件和对象字段的输出顺序,保留有业务含义的数组顺序。相同数据必须产生逐字节相同的 YAML,避免 MD5 比对触发重复下发。输出顺序不代表 Kong 的插件执行顺序。

## 4. 数据模型

沿用 [schema.sql](../gateway-manager/src/main/resources/schema.sql) 的公共字段 `id`、`enabled`、`created_at`、`updated_at`。
`plugin_configs.enabled` 按项目惯例预留,不作为第二个继承开关。

| 表 | 主要字段 | 用途 |
|---|---|---|
| `plugin_definitions` | `name` 唯一、`display_name`、`category`、`description`、`config_schema`、`default_config`、`allowed_scopes`、`rule_types`、`admin_only` | 随版本同步的插件目录,结构和默认值用 JSONB 存储 |
| `plugin_configs` | `plugin_name`、`scope_type`、`site_id`、`rule_id`、`mode`、`config` JSONB、`enforced` | 只存本层显式设置,不存派生字段、凭据或渲染后的 YAML |
| `plugin_templates`(后续) | `name`、`description`、`items` JSONB | 保存可重复应用的插件组合,不参与运行时继承 |

目录不是动态加载代码的入口。应用启动时核对定义与已注册实现;存在无法处理的存量配置时报告具体插件并停止发布。
停用仍有配置引用的定义应返回冲突,不能让已生效的策略随之消失。

### 配置约束

| `scope_type` | `site_id` | `rule_id` | 唯一键(按层级建部分唯一索引) |
|---|---|---|---|
| `GLOBAL` | 空 | 空 | `plugin_name` |
| `SITE` | 必填 | 空 | `site_id, plugin_name` |
| `RULE` | 必填 | 必填 | `site_id, rule_id, plugin_name` |

`plugin_name` 引用插件定义。`site_id` 引用 `sites.id`;为 `site_rules(site_id, id)` 增加唯一约束供复合外键引用,保证规则属于指定站点。
删除站点或规则时级联删除相应配置。用 `CHECK` 约束层级与外键组合、全局才允许强制、`OVERRIDE` 必须提供 JSON 对象、`DISABLED` 必须没有配置。
只有已经注册、通过字段和业务校验的对象才能写入,拒绝未知字段和系统管理的字段。

### 先稳定规则 ID

当前 `SiteRepositoryImpl.update()` 会删除站点的全部规则再插入。直接关联 `rule_id` 会导致修改站点名称也删除插件配置。
迁移前先把规则保存改为增量更新:

1. 在领域对象、站点查询结果和管理页面保留 `site_rules.id`,接口字段为 `ruleId`。新建规则由数据库分配 ID。
2. 更新时优先按 `ruleId` 匹配并校验归属和重复引用。旧客户端不传 ID 时,按站点内完全相同的 `path` 匹配,不能按数组下标匹配,也不能混淆 `/api` 和 `/api/`。
3. 保留的规则原地更新。改路径要保留插件时必须带 ID;旧客户端改路径视为删除后新建。修改规则类型时若已有本层插件不再适用,返回 `409`,先处理冲突再变更。
4. 在同一事务中删除已移除的规则、更新保留项、插入新增项。将现有 `(site_id, position)` 和 `(site_id, path)` 唯一约束改为可延迟检查,支持交换顺序或路径。在向 Kong 下发前主动检查约束,不能等提交时才发现冲突。

## 5. 接口与管理页面

以下路径相对于 `/api/v1`,沿用现有 API Key、[响应格式](api.md#返回格式)和操作日志。`{scope}` 代表 `global`、`sites/{siteId}` 或 `sites/{siteId}/rules/{ruleId}`。

| 方法 | 路径 | 行为 |
|---|---|---|
| GET | `/plugins`、`/plugins/{name}/schema` | 查询当前用户可用的插件及表单定义 |
| GET | `/{scope}/plugins` | 查询本层显式记录,标出被强制策略覆盖的记录 |
| PUT | `/{scope}/plugins/{name}` | 完整替换一条记录,返回保存后的记录 |
| DELETE | `/{scope}/plugins/{name}` | 删除本层记录,返回 `204`;重复删除无须重新发布 |
| GET | `/sites/{siteId}/rules/{ruleId}/plugins/effective` | 查询数据库期望的最终配置及来源,不代表 Kong 实时状态 |
| POST | `/{scope}/plugins/{name}/preview` | 预览覆盖、禁用或恢复继承对各规则的影响,不保存、不下发 |

例如 `PUT /sites/1/plugins/rate-limiting`:

```json
{
  "mode": "OVERRIDE",
  "config": { "second": 50 }
}
```

`PUT /sites/1/rules/2/plugins/rate-limiting` 提交 `{"mode":"DISABLED"}` 可单独关闭该规则的限流。
对同一地址执行 `DELETE` 恢复继承后,查询 `GET /sites/1/rules/2/plugins/effective` 的 `data` 示例:

```json
{
  "plugins": [
    {
      "name": "rate-limiting",
      "mode": "INHERIT",
      "enabled": true,
      "source": "SITE",
      "enforced": false,
      "config": { "second": 50 }
    }
  ]
}
```

`mode` 表示当前规则的选择,`source` 表示决定最终结果的层级。若站点禁用且规则继承,则 `mode=INHERIT`、`source=SITE`、`enabled=false`,不返回 `config`。
预览接受与 PUT 相同的请求体,另允许 `{"mode":"INHERIT"}` 模拟删除。返回受影响的站点数、规则数和变更前后差异。预览不锁定数据,保存时必须重新校验。

### 权限与错误

- 全局配置和强制策略只允许管理员管理。`AccessInterceptor` 显式放行目录和结构的只读接口。站点子路径沿用所有者检查,在变更锁内再次核对站点所有者、规则归属及 `admin_only`,旧接口和模板应用也不得绕过。
- 他人站点和不存在的站点均返回 `404 SITE_NOT_FOUND`,规则不存在或不属于该站点返回 `404 NOT_FOUND`。权限不足返回 `403 FORBIDDEN`。
- 强制策略阻止修改或规则类型冲突时返回 `409 CONFLICT`;参数、层级或组合不合法返回 `422 VALIDATION_FAILED`。`details` 标明插件和字段,不回显敏感值。
- 审计记录操作者、目标层级、站点和规则编号、插件名、操作及结果。目录、预览、错误和日志不得包含访问密钥、凭据或完整 `kong.yml`。

### 管理页面

沿用 `static/ui` 的 HTML、CSS 和 JavaScript。管理员从“插件管理”查看目录、编辑全局默认值和强制策略。
站点与规则详情增加“插件配置”,按定义生成表单,并排显示本层选择、最终结果和来源。继承时不把上级值写入本层表单;
“恢复继承”和“禁用”是两个独立操作。强制配置只读,标出解除后将恢复的本层设置。
全局变更提交前展示预览,特别提示原有限制被放宽、鉴权启用但站点没有密钥等情况。

## 6. 发布链路与分层

```mermaid
flowchart LR
    change["插件或站点变更"] --> lock["ConfigPublisher.change<br/>事务和变更锁"]
    lock --> save["校验权限并保存本层设置"]
    save --> snapshot["批量读取配置快照"]
    snapshot --> resolve["PluginResolver<br/>计算每条规则的生效配置"]
    resolve --> render["KongConfigRenderer<br/>生成完整 YAML"]
    render --> kong["Kong 加载"]
    kong -->|接受| file["更新 kong.yml 后提交事务"]
    kong -->|拒绝或超时| rollback["回滚数据库事务"]
```

| 位置 | 变更 |
|---|---|
| `interfaces/rest` | `PluginController`、请求和响应对象、Swagger 说明,通过应用层契约调用 |
| `application/service` | `PluginServiceApplication` 编排权限、预览、保存和审计;`ConfigPublisher.snapshot()` 批量加载插件配置,避免逐规则查询 |
| `domain/model/plugin`、`domain/service` | 插件定义、配置值对象和 `PluginResolver`,只依赖 JDK 和 `gateway-common`,不依赖 Kong、JSON 库或数据库 |
| `domain/model/proxy` | `ProxyConfiguration` 携带按规则 ID 索引的生效结果,供发布、状态检查和校准共用 |
| `infrastructure/persistence` | 数据对象、Mapper、仓储实现、JSONB 与领域值对象转换、规则增量更新 |
| `infrastructure/port/kong` | `KongPluginRegistry` 选择通用或专用渲染器,`KongConfigRenderer` 组装 Service、Route 和 Consumer |

以 `(层级,目标编号,插件名)` 建立内存索引,每条规则只解析一次,不随域名数重复计算。提交完全相同的本层记录时复用 `ConfigPublisher.change` 的变更判断跳过下发。
即使当前生效值相同,从继承改为显式覆盖仍是需要保存的变更。

Kong 拒绝配置返回 `422 KONG_REJECTED`,无响应返回 `503 KONG_UNAVAILABLE`。数据库事务不能撤销 Kong 已接受的配置。
超时但实际已加载、写文件失败或提交前中断时,以已提交的数据库为准,由启动和每分钟的 `reconcile()` 修复。
通过 `/api/v1/system/status` 判断是否同步,不能把预览当作发布成功。

## 7. 迁移与旧接口兼容

### 存量数据

在 `schema.sql` 末尾追加可重复执行的结构变更并递增首行版本。先稳定规则 ID,再在首次生成新快照前完成以下转换:

| 原数据 | 迁移结果 |
|---|---|
| `site_ip_rules` 中的站点名单 | 按原顺序分组为站点级 `ip-restriction` 覆盖 |
| `site_rules.require_key=true` | 规则级 `key-auth` 覆盖,由渲染器生成 `acl` |
| `limit_second`、`limit_minute`、`limit_hour` 至少一个有值 | 规则级 `rate-limiting` 覆盖,只保留有值的周期 |
| 无名单、无上限、未要求密钥 | 不建记录;升级时全局无默认配置,原行为不变 |

在同一迁移事务内校验转换结果并记录迁移完成标记。不能只靠 `ON CONFLICT DO NOTHING`:用户删除覆盖后重启,旧字段可能把记录重新建回来。
转换失败时回滚并报告站点、规则及插件名,不发布部分结果。切换后只读写 `plugin_configs`,旧列和旧名单表暂留,后续版本再移除。

### 旧客户端与新页面

旧站点接口仍支持 `ipAllow`、`ipDeny`、`requireKey` 和 `rateLimit`,但它们只表示**对应层级的本地覆盖**,不能表达所有继承状态。

- 旧 GET 只投影站点级 IP 名单、规则级鉴权和限流的本层覆盖。继承或禁用均用原来的空名单、`false` 或省略限流表示。不能把生效值直接返回给旧表单,否则原样保存会把继承固化为覆盖。
- 旧 POST/PUT 按原来的全量语义处理这三项。非空配置或 `true` 转为 `OVERRIDE`;空值、未传或 `false` 清除本层覆盖,已有 `DISABLED` 保持不变。其他插件和其他层级不受影响。强制期间原样回写不报错,实际变更则拒绝。
- 开启上级默认策略后,旧客户端清空本地配置会恢复继承,不保证关闭插件。启用全局默认值前应先升级依赖旧字段判断访问权限的调用方,改查 `effective`。显式禁用必须使用插件接口。
- 新页面编辑站点基本信息时,在站点 PUT 中传 `preservePlugins: true`,不提交旧插件字段。服务端保留原有规则及站点的插件设置,新规则默认继承。混用该标志和旧插件字段返回 `422`。删除规则仍会删除其配置,页面提交前提示。

## 8. 实施与验收

| 阶段 | 交付内容 | 通过条件 |
|---|---|---|
| 1. 稳定规则 | 规则 ID、增量更新、数据库约束 | 改名、调序、带 ID 改路径不丢配置;旧客户端按路径匹配;跨站点引用失败 |
| 2. 迁移已有插件 | 注册表、继承解析、存量迁移、旧 API 适配 | 无全局策略时新旧配置行为一致;重复启动、删除覆盖再启动均不改变结果 |
| 3. 开放管理 | 插件接口、预览、权限、审计、管理页面 | 预览与同一快照的发布结果一致;覆盖、禁用、恢复、强制及解除均可验证 |
| 4. 扩展插件 | CORS、请求大小限制 | 在真实 `kong:3.9.5` 上验证预检、鉴权组合和请求大小边界,管理上传不受影响 |
| 5. 复用配置 | 插件模板和批量应用 | 模板按一次性复制处理,不增加继承层级;整批校验、一次发布,失败整体回滚 |

自动化测试覆盖 `PluginResolver` 的组合表、`SchemaTest` 的升级与重入、`KongConfigRendererTest` 的稳定输出、
`ProtectionTest` 的站点隔离、`AccessTest` 的权限和 `GatewayApiTest` 的拒绝、超时及校准。保留 `ArchitectureTest` 的分层约束。

发布前在测试服务器用真实 Kong 验收:同站点多个域名共用一条规则的限额,不同规则独立计数;跨站点密钥被拒绝;
静态补斜杠仍受 IP 限制;强制策略不影响证书验证和管理页面。用 1000 个域名、50 条规则记录 YAML 大小、渲染耗时和下发耗时,确认插件数量不按域名倍增。

升级前按[运维文档](operations.md)备份数据库、静态文件和 `.env`,暂停配置写入。先在备份副本上比较迁移前后的路由、插件、鉴权和限流结果。
上线后确认 Kong 与数据库同步再开放写入。需要回退时恢复升级前的备份和对应版本的 manager,重新生成并校准 `kong.yml`;
不能仅降级镜像,旧版本不读取新插件表。恢复备份会丢失备份之后的变更。
