# Fairyland Gateway

基于 Kong 和 Java 的自托管网关。调用 API 就能绑定域名,添加反向代理或发布静态网站,HTTPS 证书自动签发和续期。

> [!WARNING]
> 项目处于早期阶段,目前只通过了自动化测试(使用模拟的 Kong 和证书机构),还没有在真实环境完成验收。请先在测试服务器上运行 `smoke.sh`、`cert-test.sh` 和 `migrate-test.sh`,不要直接用于生产环境。

## 功能

- **反向代理**:按域名和路径转发,支持 WebSocket 和多个后端地址。
- **静态网站**:上传 zip 立即发布,可以切换版本和回滚,支持单页应用。
- **自动 HTTPS**:通过 Let's Encrypt 为每个域名签发和续期证书,失败时自动重试。
- **多用户**:每个人使用自己的 API Key,普通用户只能管理自己的站点,所有修改都有日志。
- **安全变更**:Kong 不接受新配置时自动回滚,已有网站不受影响。
- **可迁移**:一条命令备份,在新服务器恢复后不用重新签发证书。

还没有实现:导入已有证书、泛域名证书、限流、管理页面、多机集群。

## 架构

```mermaid
flowchart LR
    visitor(["访客"])
    caller(["API 调用方"])

    subgraph gateway["网关(一台服务器)"]
        kong["Kong 3.9<br/>HTTPS、路由转发"]
        manager["manager(Java)<br/>API、证书、发布"]
        static["static(nginx)<br/>静态文件"]
        files[/"静态文件目录"/]
        pg[("Postgres 17")]
    end

    backend["你的后端"]
    le["Let's Encrypt"]

    visitor -->|"80 / 443"| kong
    kong ---->|"反向代理"| backend
    kong -->|"静态网站"| static
    static --> files
    caller -.->|"管理 API"| manager
    manager -.->|"下发配置"| kong
    manager -.->|"发布文件"| files
    manager -.->|"读写"| pg
    manager -.->|"申请证书"| le
```

实线是访客流量,虚线是管理流量。Kong 不连接数据库,由 manager 下发完整配置。manager 或 Postgres 停机时,网站仍可访问,Kong 也能正常重启。

## 快速开始

需要一台 Linux 服务器,装有 Docker(带 Compose 插件)、`openssl` 和 `curl`,并且 80、443 端口空闲。

```bash
git clone https://github.com/FairylandTech/fairyland-gateway.git
cd fairyland-gateway
./install.sh
```

启动一个示例后端,再用 API 给它绑定域名:

```bash
docker run -d --name demo --network gateway-net nginx:stable

KEY=$(sed -n 's/^GATEWAY_ADMIN_KEY=//p' .env)
API=http://127.0.0.1:8088/api/v1

curl -X POST $API/upstreams -H "Authorization: Bearer $KEY" -H 'Content-Type: application/json' \
  -d '{"name": "demo", "targets": ["demo:80"]}'

curl -X POST $API/sites -H "Authorization: Bearer $KEY" -H 'Content-Type: application/json' \
  -d '{"name": "示例", "domains": ["demo.example.com"],
       "rules": [{"path": "/", "type": "PROXY", "upstream": "demo"}]}'

curl -H 'Host: demo.example.com' http://127.0.0.1/
```

最后一条命令返回 nginx 的欢迎页,说明转发成功。换成自己的域名并解析到服务器后,按[证书](docs/operations.md#证书)一节启用自动 HTTPS。

## 文档

- [API 使用说明](docs/api.md):站点、静态文件发布、用户和权限、接口列表
- [部署和运维](docs/operations.md):安装、更新、证书、管理域名、备份和迁移

## 开发

需要 Java 25 和 Maven,不需要 Docker:测试使用内嵌的 Postgres,以及模拟的 Kong 和证书机构。

```bash
mvn -f manager/pom.xml test
```

| 位置 | 内容 |
|---|---|
| `docker-compose.yml` | 容器和网络 |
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

## 许可证

Copyright 2026 FairylandTech

本项目使用 [Apache License 2.0](LICENSE)。运行时使用的 Kong、nginx、Postgres 等组件遵循各自的许可证。
