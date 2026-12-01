# 班级学生成绩管理系统（grade-management）

基于 Servlet + JSP + JDBC 的班级成绩管理 Web 应用，用于 Java EE 课程综合实验。
教师端负责成绩录入、查询、修改、删除、统计分析与 Excel 批量导入导出；学生端只能查看本人成绩。

## 技术栈

| 层次 | 技术 |
| --- | --- |
| Web 层 | Java EE Servlet 4.0（`javax.servlet.*`）、JSP、JSTL 1.2（`http://java.sun.com/jsp/jstl/*`） |
| 容器 | Apache Tomcat 9.0.98（Java EE 8 基线；**不能用 Tomcat 10+**，`jakarta.*` 与 `javax.*` 不兼容） |
| 持久层 | 原生 JDBC + `PreparedStatement`（DAO 手写映射） |
| 数据库 | MySQL 8.0（库名 `grade_management`，utf8mb4） |
| 构建 | Maven 3.9（war 打包，`finalName=grade-management`） |
| 前端 | Bootstrap 5.3.3 + ECharts 5.5.0（已本地化到 `static/vendor/`，不依赖外网 CDN） |
| Excel | Apache POI 5.2.5 |

## 核心功能

- **登录与角色分流**：`t_user.role` 区分 teacher / student，登录后写入 Session，教师进 `teacherIndex.jsp`，学生进 `studentIndex.jsp`
- **成绩查询**：教师支持学号、姓名、班级、科目、学期、分数区间多条件筛选；学生只能查本人（学号取自 Session，不接受前端传参，防越权）
- **成绩录入**：分数 0~100、学号/科目/学期非空、同一学生同科同学期不可重复录入
- **修改 / 删除**：删除只接受 POST（配合页面 confirm），操作均写 `t_operation_log` 留痕（操作人、类型、内容、时间）
- **统计分析**：平均分、及格率（≥60）、优秀率（≥85）、四段分数分布柱状图
- **Excel 导入导出**：按"学号、科目名称、学期、分数"模板批量导入，逐行校验并汇总成功/失败条数；导出当前筛选结果

## 目录结构

```
src/main/java/com/score
├── servlet/     LoginServlet、ScoreQueryServlet、ScoreAddServlet、ScoreUpdateServlet、
│                ScoreDeleteServlet、ScoreStatServlet、ScoreImportServlet、ScoreExportServlet、LogServlet
├── service/     GradeService（业务校验）、UserService、SubjectService、OperationLogService
├── dao/         GradeDao(Impl)、UserDao(Impl)、SubjectDao(Impl)、OperationLogDao(Impl)
├── entity/      User、Subject、Grade、GradeVO、OperationLog
└── util/        DBUtil（连接与关闭）、ExcelUtil（POI 读写）、StringUtil
src/main/webapp  login.jsp、scoreList.jsp、scoreStat.jsp、myScore.jsp、logList.jsp、error.jsp、static/vendor
sql/init.sql     建库建表 + 测试数据
DEPLOY.md        部署手册（从零复现）
```

## 快速开始

```bash
# 1. 建库（脚本内已含测试数据）
mysql -uroot -p < sql/init.sql

# 2. 配置数据库连接
cp src/main/resources/db.properties.example src/main/resources/db.properties   # 修改其中的密码

# 3. 打包
mvn clean package -DskipTests

# 4. 部署到 Tomcat 9 并启动
copy target\grade-management.war %CATALINA_HOME%\webapps\
%CATALINA_HOME%\bin\catalina.bat run
```

访问 <http://localhost:8080/grade-management/>，测试账号：教师 `T001` / 学生 `2021001`，密码均为 `123456`。

完整的部署步骤、验证清单与常见问题见 [DEPLOY.md](DEPLOY.md)。

## 说明

- `src/main/resources/db.properties` 含本机数据库密码，已被 `.gitignore` 排除，仓库中只保留 `db.properties.example`。
- 本项目按课程基线 Java EE 8（`javax.*` + Tomcat 9）实现；同级的 `GradeManagement` 目录是 jakarta（Tomcat 11）版本，两份代码只差 Servlet/JSTL 的 import、taglib URI、pom 依赖与 web.xml 命名空间。
