# 钱途 · AI 个性化财务管家（课程版）

钱途基于 [EasyAccountsOpenSource](https://github.com/QingHeYang/EasyAccountsOpenSource) 二次开发，用于高级软件工程课程。可在自己的电脑上记录收支、管理账户、查看今日预算、制定储蓄计划、复盘消费，并选配 AI 对话和辅助记账。支持多个用户注册，每个用户有独立账本。

[下载源码 ZIP](https://github.com/lpyaa/qiantu-course/archive/refs/heads/main.zip) · [反馈问题](https://github.com/lpyaa/qiantu-course/issues)

## 在本机运行

1. 安装并启动 [Docker Desktop](https://www.docker.com/products/docker-desktop/)，Windows 请使用 Linux 容器。Linux 也可使用 Docker Engine 和 Compose v2。
2. 下载 ZIP 并完整解压，进入包含 compose.yaml 的文件夹。也可以用 Git 获取源码。

   ~~~sh
   git clone https://github.com/lpyaa/qiantu-course.git
   cd qiantu-course
   ~~~

3. **Windows** 双击 start.cmd。**macOS / Linux** 在该目录打开终端，运行 `sh start.sh`（需要 OpenSSL）。脚本在首次运行时生成 .env 并启动四个容器。首次构建需要联网下载镜像和依赖，可能花几分钟或更久。
4. 打开 **[http://127.0.0.1:8090](http://127.0.0.1:8090)**，选择注册，创建自己的账号。没有预设登录密码。若页面暂时显示 502，请等待数据库迁移和后端启动完成后刷新。可先添加一条测试支出，刷新后确认记录保留。

如果习惯手动启动，可在项目根目录新建 .env，写入一行 DB_PASSWORD=加上自己生成的随机密码（建议至少 32 位英文字母和数字），再执行以下命令。已有 .env 时请保留原密码。

~~~sh
docker compose up -d --build
~~~

| 操作 | 在项目目录中运行 |
| --- | --- |
| 检查服务状态 | `docker compose ps -a` |
| 排查启动失败 | `docker compose logs --tail=80 db server ai web` |
| 暂停 / 恢复 | `docker compose stop` / `docker compose start` |
| 更新源码后重新构建 | `docker compose up -d --build` |

端口冲突时，在 .env 另起一行填写 WEB_PORT=8091，重新运行启动脚本，改用 http://127.0.0.1:8091 访问。默认只监听本机。请勿直接把课程环境暴露到公网。

## 可选的 AI 模型

基础手动记账无需模型密钥。AI 容器提供接口，模型权重需单独准备。默认连接宿主机上的 [Ollama](https://ollama.com/)，在宿主机执行以下命令并保持服务运行。

~~~sh
ollama pull qwen2.5:7b
~~~

容器需要能访问 host.docker.internal 的 11434 端口。如果 Ollama 只允许回环访问，请配置仅限可信 Docker 网络的访问权限。也可以在 .env 中添加下列配置，指向自己的兼容服务，然后重新运行启动脚本。

~~~dotenv
LLM_URL=http://host.docker.internal:11434/v1
LLM_MODEL=qwen2.5:7b
LLM_KEY=ollama
~~~

使用外部模型时，提示词及相关账务内容可能发送给服务商。行情、资讯等联网功能也依赖外部服务。请用模拟数据体验，勿上传 .env、真实账本或含个人信息的日志。

## 数据保存

MySQL、账号映射、图片、备份及 AI 会话使用 Docker 命名卷。保留项目目录名和 .env。更改目录名可能让 Compose 选择另一组卷。**不要执行 docker compose down -v**，该命令会删除数据卷。搬迁前请停止服务、备份全部卷和 .env。单独导出原始 yd_jz 库不包含其他账号的独立账本。

## 源码与 Android

- Web/ydjz_web_v2 包含 Vue 3 桌面端、移动端及 Capacitor Android 工程。
- Server/YD_JZ 包含 Java 17 与 Spring Boot 服务。Server/MySQL 提供初始化脚本，后续迁移由 Liquibase 执行。
- ai/KoalaqHub 包含 Python AI 服务和 OCR 代码。

Android 客户端需要可从手机访问的后端。请自行配置可信的 HTTPS 入口，复制 Web/ydjz_web_v2/.env.mobile.example 为同目录的 .env.mobile，把两个地址分别指向自己的 /api 和 /ai。在该目录使用 Node.js 22、pnpm 10 和 Android Studio（SDK 35）构建。

~~~sh
pnpm install --frozen-lockfile
pnpm run cap:sync
pnpm run cap:open
~~~

仓库不含指向课程演示服务器的调试 APK、签名密钥或个人账本。

## 来源与使用范围

感谢 [EasyAccounts](https://github.com/QingHeYang/EasyAccounts) 和原项目贡献者。本仓库为独立课程改编版，保留[上游项目说明](UPSTREAM.md)及原作者的禁止商业用途声明。仅供个人本地体验、学习与课程交流。第三方依赖遵循各自许可。
