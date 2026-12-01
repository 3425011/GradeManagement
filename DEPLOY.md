# 部署手册 DEPLOY.md

班级学生成绩管理系统（grade-management）——从零开始的可复现部署说明。
本文档假设读者**没有参与本项目开发**，只需按顺序执行命令即可完成部署并验证。

---

## 1. 环境前提

| 组件 | 版本要求 | 本文验证版本 | 说明 |
| --- | --- | --- | --- |
| JDK | 8 及以上 | JDK 21.0.10 | 编译目标为 Java 11；若容器用的 JDK 8，把 pom 里的 release 改成 8 |
| Maven | 3.8+ | 3.9.15 | 执行构建打包 |
| Tomcat | **9.0.x** | 9.0.98 | 必须是 Tomcat 9（Servlet 4.0 / javax）；**不能用 Tomcat 10+**，原因见第 8 节第 1 条 |
| MySQL | 8.0 | 8.0.46 | 存储用户、科目、成绩、操作日志 |

> 本项目的 Servlet/JSP 依赖使用 `javax.servlet.*`（Servlet 4.0）与 JSTL 1.2（`http://java.sun.com/jsp/jstl/core` 标签库），
> 因此**必须**部署在 Tomcat 9 上；放入 Tomcat 10/11 会因 `NoClassDefFoundError: javax/servlet/http/HttpServlet` 启动失败。

环境变量（Windows 示例）：

```bat
set JAVA_HOME=D:\JAVA21
set CATALINA_HOME=D:\apache-tomcat-9.0.98\apache-tomcat-9.0.98
set PATH=%JAVA_HOME%\bin;%CATALINA_HOME%\bin;%PATH%
```

## 2. 获取源码

```bash
git clone https://github.com/3425011/GradeManagement.git
cd GradeManagement
```

## 3. 初始化数据库

```bash
# 方式一：命令行（Windows 需写全 mysql.exe 路径）
"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -uroot -p < sql/init.sql

# 方式二：Navicat / MySQL Workbench 打开 sql/init.sql 全选执行
```

脚本会创建数据库 `grade_management`（utf8mb4），建立 4 张表并写入测试数据：
7 个账号、3 门科目、45 条成绩、若干操作日志。脚本可重复执行（开头会先 DROP 旧表）。

验证：

```sql
USE grade_management;
SELECT COUNT(*) FROM t_user;      -- 期望 7
SELECT COUNT(*) FROM t_subject;   -- 期望 3
SELECT COUNT(*) FROM t_grade;     -- 期望 45
```

## 4. 配置数据库连接

连接配置支持四级覆盖，**同名键按下面的顺序取第一个非空值**，因此同一份 WAR 可以部署到不同环境而不必重新打包：

| 优先级 | 来源 | 写法 | 何时用 |
| --- | --- | --- | --- |
| 1（最高） | JVM 系统属性 | `set CATALINA_OPTS=-Djdbc.url=... -Djdbc.username=... -Djdbc.password=...` | 临时排障、CI 里注入 |
| 2 | 环境变量 | `GRADE_DB_URL` / `GRADE_DB_USER` / `GRADE_DB_PASSWORD` | 不想把口令写进任何文件 |
| 3 | 容器外部文件 | `%CATALINA_HOME%\conf\grade.properties` | **推荐**：换机器只改这一个文件 |
| 4（兜底） | WAR 内 `classpath:db.properties` | 随包分发 | 本机开发 |

### 4.1 外部配置文件（推荐）

在 Tomcat 的 `conf` 目录下新建 `grade.properties`，内容与 `db.properties` 相同：

```properties
jdbc.url=jdbc:mysql://localhost:3306/grade_management?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf8
jdbc.username=root
jdbc.password=你的密码
```

改完**重启 Tomcat 即生效**，不需要重新 `mvn package`。是否生效可以直接看健康检查的 `dbConfig` 字段（见第 7 节）。

### 4.2 源码内配置（本机开发用）

```bash
cp src/main/resources/db.properties.example src/main/resources/db.properties
```

按本机环境修改 `src/main/resources/db.properties`：

```properties
jdbc.driver=com.mysql.cj.jdbc.Driver
jdbc.url=jdbc:mysql://localhost:3306/grade_management?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf8
jdbc.username=root
jdbc.password=你的密码
```

> `db.properties` 已被 `.gitignore` 排除，修改后不会误提交。

## 5. 构建

```bash
mvn clean package -DskipTests
```

成功标志：控制台出现 `BUILD SUCCESS`，产物为 `target/grade-management.war`（约 24 MB，含 POI 与本地静态资源）。

## 6. 部署与启动

### 6.1 一键脚本（推荐）

```powershell
# 构建
mvn clean package -DskipTests

# 部署 + 启动 + 自检，全部由脚本完成
pwsh -File deploy\start.ps1

# 停止
pwsh -File deploy\stop.ps1
```

`start.ps1` 依次做 6 件事，任一环节失败都会以非 0 退出码结束并打印日志尾部：

1. 校验 `JAVA_HOME`、Tomcat 目录、WAR 是否存在（并打印大小）；
2. 检查目标端口是否被占用，占用则先 `shutdown.bat`，15 秒仍不放就强制结束监听进程；
3. 备份旧 WAR 为 `grade-management.war.bak`，删除旧的展开目录与 `work` 缓存；
4. 拷贝新 WAR；
5. `startup.bat` 启动；
6. 轮询 `http://localhost:8080/grade-management/health`，直到返回 200 或超时（默认 120 秒）。

成功时会打印耗时和完整的健康检查 JSON；失败会打印 `catalina.*.log` 最后 40 行。

常用参数：`-TomcatHome`、`-Port`、`-War`、`-TimeoutSec`。例如换端口：

```powershell
pwsh -File deploy\start.ps1 -Port 8081
```

### 6.2 手工部署（理解每一步时用）

```bash
# 1) 清理旧部署（首次部署可跳过）
rm -rf %CATALINA_HOME%/webapps/grade-management %CATALINA_HOME%/webapps/grade-management.war
rm -rf %CATALINA_HOME%/work/Catalina/localhost/grade-management

# 2) 拷贝 WAR（文件名即上下文路径）
copy target\grade-management.war %CATALINA_HOME%\webapps\

# 3) 前台启动，便于观察日志（Ctrl+C 停止）
%CATALINA_HOME%\bin\catalina.bat run
```

启动成功的日志特征：

```
信息 [main] org.apache.catalina.startup.Catalina.start [9817]毫秒后服务器启动
```

Linux 下把 `copy` 换成 `cp`、`catalina.bat run` 换成 `bin/catalina.sh run` 即可。

## 7. 访问验证

### 7.1 健康检查（先于浏览器）

```bash
curl -i http://localhost:8080/grade-management/health
```

正常返回 `HTTP/1.1 200` 与下面的 JSON；数据库不通时返回 `HTTP/1.1 503`，`status` 为 `DOWN`，`error` 给出原因：

```json
{
  "status": "UP",
  "app": "grade-management",
  "db": "UP",
  "dbLatencyMs": 3,
  "dbConfig": "D:\\apache-tomcat-9.0.98\\apache-tomcat-9.0.98\\conf\\grade.properties",
  "dbUrl": "jdbc:mysql://localhost:3306/grade_management?...",
  "uptimeSec": 11,
  "javaVersion": "21.0.10",
  "checkedAt": "2026-12-01 19:12:40"
}
```

三个字段最有用：`db` 判断数据库连不连得上，`dbConfig` 判断实际用的是哪份配置，`dbLatencyMs` 判断连接是否变慢。该端点不需要登录，也不写库，可以直接给监控用。

### 7.2 浏览器访问

浏览器打开：

```
http://localhost:8080/grade-management/
```

测试账号（密码均为 `123456`）：

| 账号 | 角色 | 可见功能 |
| --- | --- | --- |
| T001 | 教师 | 成绩查询/新增/修改/删除、统计分析、操作日志、Excel 导入导出 |
| 2021001 | 学生 | 仅本人成绩，含不及格提醒，无法访问教师功能 |

验证清单：

1. 教师登录 → 成绩列表出现 45 条记录；
2. 点「＋ 新增成绩」，选学生、科目，学期填 `2025-2026-2`，分数 `91` → 顶部提示「成绩录入成功」，列表首行出现该记录；
3. 重复提交同一学生/科目/学期 → 提示「该学生该科目该学期已有成绩，请勿重复录入」（业务规则生效）；
4. 「统计分析」→ 选科目 + 学期 → 平均分/及格率/优秀率数字与柱状图同时出现；
5. 「操作日志」→ 能看到刚才的新增记录，操作人为 T001。

## 8. 常见问题与故障分支

### 8.1 先看健康检查，再看日志

任何“打不开”的问题，第一步都是 `curl http://localhost:8080/grade-management/health`：

| 健康检查结果 | 含义 | 下一步 |
| --- | --- | --- |
| 连接被拒绝（curl 报 Connection refused） | Tomcat 没起来或端口不对 | 看 `logs\catalina.*.log` 最后 40 行；确认端口 |
| 200 + `"db":"UP"` | 服务和数据库都正常 | 问题在前端或浏览器缓存，按 8.2 排查 |
| 503 + `"db":"DOWN"` | 应用起来了，但连不上数据库 | 看 `error` 字段：`Access denied` → 口令错；`Communications link failure` → MySQL 没启动；`Unknown database` → 没执行 `sql/init.sql` |
| 404 | 上下文路径不对或 WAR 没展开 | 确认 `webapps\grade-management\` 目录存在，URL 带 `/grade-management` |

### 8.2 常见问题

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 启动报 `NoClassDefFoundError: javax/servlet/http/HttpServlet` | 用了 Tomcat 10/11（jakarta 命名空间） | 换 Tomcat 9；不要把 `javax.*` 改回 `jakarta.*` |
| 访问 404 | WAR 未解压或上下文路径不对 | 确认 `webapps/grade-management/` 目录已生成，URL 带 `/grade-management` |
| 页面无样式、弹窗不能弹出 | 之前引用 jsdelivr CDN，被网络拦截 | 本项目已把 Bootstrap 5.3.3 与 ECharts 5.5.0 放入 `static/vendor/`，若仍无样式请清理浏览器缓存后强刷 |
| 报 `Access denied for user 'root'@'localhost'` | 数据库口令不对 | **不需要重新打包**：改 `conf/grade.properties`（第 4.1 节）后重启；或改 `GRADE_DB_PASSWORD` 环境变量 |
| 报 `The server time zone value '?й???' is unrecognized` | 连接串缺少时区参数 | URL 加 `serverTimezone=Asia/Shanghai` |
| 8080 端口被占用 | 已有 Tomcat/其他服务监听 | `pwsh -File deploy\start.ps1` 会自动停旧实例；手工处理用 `netstat -ano | findstr :8080` 找到 PID 后结束，或改 `conf/server.xml` 的 Connector 端口 |
| 一键脚本报“端口仍被占用” | 旧进程不是用 `startup.bat` 起的（如 `catalina.bat run` 前台窗口），`shutdown.bat` 停不掉 | 脚本已回落到强杀监听 PID；若仍失败，手动 `Stop-Process -Id <PID> -Force` |
| 一键脚本报“health 返回 503” | 应用正常但数据库不可用 | 按 8.1 的 `error` 字段处理；脚本会在 12 秒左右快速失败，不会等满 120 秒 |
| 中文乱码 | 数据库/连接/JSP 编码不一致 | 建库用 utf8mb4，连接串带 `characterEncoding=utf8`，JSP 均为 UTF-8 |
| 登录后立刻跳回登录页 | Session 失效（浏览器禁用 Cookie） | 允许 Cookie，或确认未开启隐私模式 |
