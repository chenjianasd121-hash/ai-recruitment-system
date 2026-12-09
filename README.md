# TalentGraph AI 招聘系统

TalentGraph 面向求职者、招聘企业和平台管理员，覆盖从简历整理、岗位发布到双向推荐、投递和面试的流程。系统把简历中的技能、项目和经历整理成可追溯的证据，再与企业确认的岗位要求逐项匹配。匹配详情保留分数、主要依据和待补充项，方便求职者理解推荐结果，也方便招聘人员复核。

## 三类用户能做什么

| 角色 | 功能 |
| --- | --- |
| 求职者 | 上传简历或维护简历内容，管理默认简历，查看能力图谱和岗位推荐。可以投递、查看进度、撤回符合条件的申请，以及通过消息中心与企业沟通。 |
| 招聘企业 | 维护企业资料、发布和关闭岗位，把职位描述转为结构化要求，确认各项要求并调整权重。可以查看候选人推荐、发出邀请、处理投递和安排面试。 |
| 平台管理员 | 管理用户、简历和岗位，审核企业，查看平台概览和安全日志。可以检查文档解析任务、重试失败任务，以及查阅匹配记录和算法配置。 |

## 从简历到推荐

1. **提取简历证据**。Java 后端处理上传和任务状态，Python 服务从 PDF 或 DOCX 提取正文，并调用通义千问整理简历内容。后端保存证据的结构化内容、原文片段和版本。手工维护的简历也有对应的证据生成流程。
2. **确认岗位要求**。企业可以提交职位描述进行解析，核对生成的要求，并确认匹配权重。系统保存要求与权重的版本，后续可以据此查阅一轮匹配所使用的配置。
3. **生成双向推荐**。后端的 V2 匹配引擎把岗位要求与候选人的简历证据关联，按维度和权重计算匹配结果。推荐详情会呈现可满足的要求、需要核对或补充的要求、相关证据和匹配分数。求职者可按城市、期望薪资和最低匹配分筛选岗位。
4. **跟进招聘**。投递、邀请和面试安排由业务后端管理。个人和企业可以通过消息中心沟通，并在各自的页面查询相关记录。

## 目录和技术栈

| 目录 | 技术与职责 |
| --- | --- |
| [`frontend-new/`](frontend-new/) | Vue 3、TypeScript、Vite、Element Plus、Pinia 和 ECharts。包含个人端、企业端和管理端页面。 |
| [`backend/`](backend/) | Java 17、Spring Boot 3.3、MyBatis-Plus。提供认证、业务接口、匹配引擎和异步任务。达梦和 H2 配置用于业务数据，Neo4j 用于人物、简历、技能、岗位等图数据的投影与查询。 |
| [`ai-service/`](ai-service/) | Python、FastAPI、Uvicorn、pypdf 和 python-docx。负责文档正文提取、通义千问调用、候选人洞察及部分匹配辅助推断。 |

后端的 [V2 匹配实现](backend/src/main/java/com/example/aimatch/service/matching/v2/) 和 [关系数据库脚本](backend/src/main/resources/) 是查看评分、任务和持久化逻辑的入口。前端的 [路由模块](frontend-new/src/router/modules/) 按角色组织页面。

## 本地开发

以下命令使用 PowerShell，从仓库根目录打开三个终端分别执行。准备 JDK 17、Maven、Python 3.10 或以上、Node.js 20 和 npm。后端的 [Maven 配置](backend/pom.xml) 使用本地达梦 JDBC 驱动。即使选择 H2 演示数据库，Maven 构建也需要能读取 `DmJdbcDriver11.jar`，请把示例路径替换为本机路径。本地 H2 验证使用了 `DmJdbcDriver11` 8.1.4.6。

### 1. 启动 AI 服务

在 `ai-service/.env` 中为文档解析配置自己的 `DASHSCOPE_API_KEY`。可用 `QWEN_MODEL` 或 `QWEN_MODELS` 选择模型。默认上传路径指向同一份工作区中的 `backend/uploads/`。若修改 `UPLOAD_DIR`，两个服务应能访问同一个目录。

```powershell
cd ai-service
python -m venv .venv
./.venv/Scripts/python.exe -m pip install -r requirements.txt
./.venv/Scripts/python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

打开 `http://127.0.0.1:8000/health` 查看服务状态和模型配置。响应中的 `dashScopeKeyConfigured` 表示是否已提供密钥。

### 2. 启动 Java 后端

[`demo` 配置](backend/src/main/resources/application-demo.yml) 使用本地文件型 H2。首次启动需要启用 SQL 初始化以创建基础表。当前版本运行 H2 时，兼容迁移可能记录 `IDENTITY(1,1)` 语法警告。可以先用注册和登录接口验证演示库是否已初始化。

```powershell
cd backend
$env:APP_PROFILE = "demo"
$env:SPRING_SQL_INIT_MODE = "always"
$env:JWT_SECRET = "replace-with-your-own-long-local-secret"
$env:AI_SERVICE_URL = "http://127.0.0.1:8000"
$env:NEO4J_URI = "bolt://127.0.0.1:7687"
mvn "-Ddm.jdbc.driver.path=C:/path/to/DmJdbcDriver11.jar" spring-boot:run
```

业务接口前缀为 `http://localhost:8081/api`。使用达梦联调时，先按 [达梦建表脚本](backend/src/main/resources/schema-dm.sql) 准备项目数据库，再为 `dm` 配置提供 `DM_URL`、`DM_USERNAME` 和 `DM_PASSWORD`。上面的命令将图数据库地址指向本机。联调图谱功能时，启动自己的 Neo4j 实例，并配置 `NEO4J_URI`、`NEO4J_USERNAME` 和 `NEO4J_PASSWORD`。

### 3. 启动前端

```powershell
cd frontend-new
npm ci
npm run dev
```

打开 `http://localhost:5173`。开发环境的 [接口配置](frontend-new/.env.development) 默认将请求发往 `http://localhost:8081/api`。如果后端地址不同，可通过 `VITE_API_BASE_URL` 覆盖。

## 验证入口

- 前端在 `frontend-new/` 运行 `npm run typecheck` 或 `npm run build`。
- 后端在 `backend/` 运行 `mvn "-Ddm.jdbc.driver.path=C:/path/to/DmJdbcDriver11.jar" "-Dtest=MatchingEngineV2Test,MatchingFacadeTest" test`，检查匹配引擎和调用接口。仓库也包含需要外部服务的 [达梦和 Neo4j 集成测试](backend/src/test/java/com/example/aimatch/config/)。
- 业务联调可以从创建测试简历和测试岗位开始。确认岗位要求后检查推荐详情，随后走一遍投递、企业处理及状态回显。

### 本地验证结果

在 Windows、JDK 17、Python 3.10 和 Node.js 20 下，前端类型检查、生产构建和开发服务器首页请求均通过。H2 后端的注册和登录接口返回 HTTP 200，AI 服务的 `/health` 返回 HTTP 200，并通过了 PDF 与 DOCX 正文提取检查。`MatchingEngineV2Test` 和 `MatchingFacadeTest` 共 8 项测试全部通过。通义千问真实调用、达梦和 Neo4j 集成需要各自的服务配置，本次验证覆盖本地演示环境。
