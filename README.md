<a href="https://lpyaa.github.io/qiantu-course/"><img width="100%" src="docs/cover.png" alt="钱途 · AI 个性化财务管家｜今天记一笔，明天多一点。"></a>

<div align="center">

**[🌅 打开安装指南](https://lpyaa.github.io/qiantu-course/)**　 · 　**[📦 下载源码 ZIP](https://github.com/lpyaa/qiantu-course/archive/refs/heads/main.zip)**　 · 　[反馈问题](https://github.com/lpyaa/qiantu-course/issues)

![Docker Compose](https://img.shields.io/badge/Docker-Compose%20v2-3456BC?logo=docker&logoColor=white) ![Vue](https://img.shields.io/badge/Vue-3-247D69?logo=vuedotjs&logoColor=white) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-Java%2017-426739?logo=springboot&logoColor=white) ![Python](https://img.shields.io/badge/Python-AI%20%2B%20OCR-7851A9?logo=python&logoColor=white)

</div>

## 钱途能帮你做什么？

<table>
<tr><td width="50%" valign="top">

### 🧾 记下每一笔

分账户记录收入、支出和转账。每位注册用户都有独立账本，可在桌面和移动网页上查看。

</td><td width="50%" valign="top">

### 🗓️ 看懂今天的预算

记完午饭和通勤费，看看今天还剩多少预算。月底再回顾哪些分类花得最多。

</td></tr>
<tr><td valign="top">

### 🎯 为想做的事存钱

给旅行、换电脑或应急金设一个目标，跟踪储蓄进度，再安排下一笔支出。

</td><td valign="top">

### ✨ 让 AI 帮忙记账

配置模型后，试着说「午饭花了 28 元」。也可以用票据识别减少手动输入，确认金额和分类后再入账。

</td></tr>
</table>

## 🚀 从下载到第一笔账

> **第一次使用？** [按你的操作系统查看图文指南 →](https://lpyaa.github.io/qiantu-course/#install)  
> 基础记账无需模型密钥。首次启动要联网下载依赖，请预留几分钟或更长时间。

1. 安装并启动 [Docker Desktop](https://www.docker.com/products/docker-desktop/)，Windows 请选择 Linux 容器。Linux 也可使用 Docker Engine 和 Compose v2。
2. [下载 ZIP](https://github.com/lpyaa/qiantu-course/archive/refs/heads/main.zip) 并完整解压，进入包含 `compose.yaml` 的文件夹。
3. 按下表启动。脚本会生成本机专用的数据库密码，保存在 `.env` 中。

| 操作系统 | 启动方式 |
| :--- | :--- |
| 🪟 Windows | 双击 `start.cmd` |
| 🍎 macOS | 在终端运行 `sh start.sh`，需要 OpenSSL |
| 🐧 Linux | 在终端运行 `sh start.sh`，需要 OpenSSL |

打开 **[本机的钱途](http://127.0.0.1:8090)**，注册一个 3 至 10 位、不含空格的用户名。试着新建一个账户，记一笔支出，再刷新查看余额。若出现 502，请等待数据库和后端启动完成后刷新。

<details>
<summary><strong>使用 Git 获取源码或手动启动</strong></summary>

~~~sh
git clone https://github.com/lpyaa/qiantu-course.git
cd qiantu-course
~~~

可以按上表运行启动脚本。若需手动启动，请在项目根目录新建 `.env`，填写 `DB_PASSWORD=你的随机密码`，将示例替换为至少 32 位随机英文字母和数字。已有文件请保留原密码。

~~~sh
docker compose up -d --build
~~~

</details>

## 🛠️ 日常使用与排障

| 操作 | 在项目目录中运行 |
| --- | --- |
| 检查服务状态 | `docker compose ps -a` |
| 排查启动失败 | `docker compose logs --tail=80 db server ai web` |
| 暂停 / 恢复 | `docker compose stop` / `docker compose start` |
| 更新源码后重新构建 | `docker compose up -d --build` |

端口冲突时，在 .env 另起一行填写 WEB_PORT=8091，重新运行启动脚本，改用 http://127.0.0.1:8091 访问。默认只监听本机。请勿直接把本机服务暴露到公网。

<a id="ai"></a>

## ✨ 连接 AI 模型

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

## 🔐 保护你的账本

MySQL、账号映射、图片、备份及 AI 会话使用 Docker 命名卷。保留项目目录名和 .env。更改目录名可能让 Compose 选择另一组卷。**不要执行 docker compose down -v**，该命令会删除数据卷。搬迁前请停止服务、备份全部卷和 .env。单独导出原始 yd_jz 库不包含其他账号的独立账本。

<a id="android"></a>

## 📱 源码与 Android

- Web/ydjz_web_v2 包含 Vue 3 桌面端、移动端及 Capacitor Android 工程。
- Server/YD_JZ 包含 Java 17 与 Spring Boot 服务。Server/MySQL 提供初始化脚本，后续迁移由 Liquibase 执行。
- ai/KoalaqHub 包含 Python AI 服务和 OCR 代码。

Android 客户端需要可从手机访问的后端。请自行配置可信的 HTTPS 入口，复制 Web/ydjz_web_v2/.env.mobile.example 为同目录的 .env.mobile，把两个地址分别指向自己的 /api 和 /ai。在该目录使用 Node.js 22、pnpm 10 和 Android Studio（SDK 35）构建。

~~~sh
pnpm install --frozen-lockfile
pnpm run cap:sync
pnpm run cap:open
~~~

仓库不含预编译 APK、签名密钥或个人账本。

## 来源与使用范围

感谢 [EasyAccounts](https://github.com/QingHeYang/EasyAccounts) 和原项目贡献者。钱途基于 [EasyAccountsOpenSource](https://github.com/QingHeYang/EasyAccountsOpenSource) 二次开发，保留[上游项目说明](UPSTREAM.md)及原作者的禁止商业用途声明。仅供个人本地体验、学习与交流。第三方依赖遵循各自许可。
