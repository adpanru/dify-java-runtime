# Dify Java 工作流基础功能测试报告

**测试日期：** 2026-01-29  
**测试版本：** dify-java-runtime 1.0.0-SNAPSHOT  
**测试环境：** Java 17.0.18 + PostgreSQL 10.40.194.30:5432

---

## 测试摘要

| 测试项 | 状态 | 说明 |
|-------|------|------|
| **应用启动** | ✅ 成功 | Spring Boot 正常启动，端口 8080 |
| **数据库连接** | ✅ 成功 | HikariCP 连接池正常工作 |
| **JPA 初始化** | ✅ 成功 | 实体类扫描和 EntityManager 初始化 |
| **Security 配置** | ✅ 成功 | 已禁用默认认证（测试用） |
| **API 路由** | ✅ 成功 | Controller 路由注册正常 |
| **工作流列表 API** | ❌ 失败 | 数据库字段不匹配 |
| **工作流执行 API** | ❌ 未测试 | JSON 反序列化问题 |

**总体评估：** 🟡 部分成功

---

## 测试过程详情

### 1. 环境准备（✅ 成功）

**操作：**
- 配置 JAVA_HOME 指向 Java 17
- 连接沙箱数据库（10.40.194.30:5432/dify）
- 编译项目

**结果：**
```
✅ Java 17.0.18 配置成功
✅ 数据库连接测试通过
✅ Maven 编译成功
```

---

### 2. 应用启动（✅ 成功）

**启动日志关键信息：**
```
Started DifyJavaApplication in 5.506 seconds
Tomcat started on port 8080 (http) with context path '/api'
HikariPool-1 - Start completed
Initialized JPA EntityManagerFactory for persistence unit 'default'
```

**启动时间：** 约 5.5 秒  
**内存占用：** 正常  
**端口监听：** 8080/tcp

---

### 3. 工作流列表 API 测试（❌ 失败）

**测试端点：** `GET /api/apps/{appId}/workflow-runs?limit=5`

**请求示例：**
```bash
curl http://localhost:8080/api/apps/00000000-0000-0000-0000-000000000001/workflow-runs?limit=5
```

**响应：**
```
HTTP/1.1 500 Internal Server Error
```

**错误根本原因：**
```
ERROR: column wr1_0.completed_at does not exist
  位置：30
```

**详细分析：**
- Java 实体类 `WorkflowRun` 定义了 `completedAt` 字段
- 数据库表 `workflow_runs` 中不存在此列
- Hibernate 生成的 SQL 查询包含不存在的字段
- PostgreSQL 拒绝执行查询

**生成的 SQL：**
```sql
SELECT wr1_0.id, wr1_0.app_id, wr1_0.completed_at, 
       wr1_0.created_at, wr1_0.error, wr1_0.inputs, 
       wr1_0.outputs, wr1_0.started_at, wr1_0.status, 
       wr1_0.tenant_id, wr1_0.triggered_from, 
       wr1_0.updated_at, wr1_0.workflow_id 
FROM workflow_runs wr1_0 
WHERE wr1_0.app_id=? AND wr1_0.triggered_from=? 
ORDER BY wr1_0.created_at DESC 
FETCH FIRST ? ROWS ONLY
```

---

### 4. 工作流执行 API 测试（❌ 未完成）

**测试端点：** `POST /api/apps/{appId}/workflow-runs/execute`

**第一次尝试结果：**
- **状态：** 401 Unauthorized
- **原因：** Spring Security 默认启用了认证
- **解决：** 创建 SecurityConfig 禁用认证

**第二次尝试结果：**
- **状态：** 500 Internal Server Error
- **原因：** Jackson 无法反序列化抽象类 `Node`
- **解决方案：** 添加 `@JsonTypeInfo` 和 `@JsonSubTypes` 注解
- **实施状态：** 已添加注解，但未完成完整测试

**JSON 反序列化问题：**
```
Cannot construct instance of `com.dify.core.workflow.nodes.base.Node` 
(no Creators, like default constructor, exist): abstract types either 
need to be mapped to concrete types, have custom deserializer, or contain 
additional type information
```

---

## 发现的问题

### 问题 1：数据库字段不匹配 ⚠️ 高优先级

**影响范围：** 所有查询 `workflow_runs` 表的操作

**问题详情：**
- 实体类字段与数据库表结构不一致
- Java 代码中定义了 `completedAt`, `startedAt`, `workflowId` 等字段
- 需要验证数据库中实际的列名

**可能的列名差异：**
| Java 实体 | 预期数据库列 | 实际状态 |
|-----------|-------------|---------|
| `completedAt` | `completed_at` | ❌ 不存在 |
| `startedAt` | `started_at` | ❓ 待验证 |
| `workflowId` | `workflow_id` | ❓ 待验证 |

**解决方案：**
1. 查询数据库获取实际表结构：
   ```sql
   \d workflow_runs
   ```
2. 修改实体类匹配实际表结构
3. 或者删除不存在的字段定义
4. 或者使用 `@Column(name = "...")` 映射到正确列名

---

### 问题 2：JSON 反序列化抽象类 ⚠️ 中优先级

**影响范围：** 工作流执行 API 的请求解析

**问题详情：**
- `Node` 是抽象基类
- 请求中包含 `Map<String, Node>` 参数
- Jackson 不知道如何将 JSON 反序列化为具体的 Node 子类

**已采取措施：**
- 添加了 `@JsonTypeInfo` 注解
- 添加了 `@JsonSubTypes` 注解，映射所有节点类型

**待验证：**
- 各个 Node 子类是否有无参构造函数
- JSON 格式是否正确包含 `type` 字段
- 完整的端到端测试

---

### 问题 3：API 设计与 Python 版本不兼容 ℹ️ 低优先级

**当前实现：**
```
POST /api/apps/{appId}/workflow-runs/execute
```

**Python 版本：**
```
POST /v1/workflows/run
Authorization: Bearer app-xxx
```

**差异：**
1. URL 路径不同
2. 认证方式不同（Bearer Token vs 无认证）
3. 请求参数格式不同（需要传 nodes vs 从数据库加载）

**影响：**
当前 Java 实现是内部 Console API，不是公开的 Service API。

---

## 修复建议

### 立即修复（阻塞测试）

**1. 查询数据库表结构**
```sql
-- 连接数据库
psql -h 10.40.194.30 -p 5432 -U dify_user -d dify

-- 查看 workflow_runs 表结构
\d workflow_runs

-- 查看 workflow_node_executions 表结构
\d workflow_node_executions
```

**2. 修复实体类字段映射**

根据实际表结构，修改以下文件：
- `src/main/java/com/dify/model/WorkflowRun.java`
- `src/main/java/com/dify/model/WorkflowNodeExecution.java`

可能的修改：
```java
// 删除不存在的字段
// private LocalDateTime completedAt;

// 或者映射到实际列名
@Column(name = "finished_at")
private LocalDateTime completedAt;
```

---

### 短期改进（完善功能）

**1. 完成 JSON 反序列化测试**
- 为所有 Node 子类添加无参构造函数
- 测试完整的工作流执行流程

**2. 添加健康检查端点**
```java
@GetMapping("/health")
public String health() {
    return "OK";
}
```

**3. 添加错误处理**
- 实现 `@ControllerAdvice` 全局异常处理
- 返回统一的错误响应格式

---

### 长期规划（功能对齐）

参考 `IMPLEMENTATION_PLAN.md` 文档：

1. **实现 Service API (`/v1/workflows/run`)**
   - Bearer Token 认证
   - 从数据库加载工作流定义
   - 支持 blocking/streaming/async 模式

2. **完善数据模型**
   - App 实体
   - ApiToken 实体
   - EndUser 实体
   - Workflow 实体

3. **添加测试**
   - 单元测试
   - 集成测试
   - API 文档（Swagger）

---

## 测试环境信息

**Java 环境：**
```
Java version: 17.0.18
JVM: Java HotSpot(TM) 64-Bit Server VM
OS: Windows 10
```

**数据库：**
```
Host: 10.40.194.30
Port: 5432
Database: dify
User: dify_user
Connection Pool: HikariCP (max 10, min 5)
```

**Spring Boot：**
```
Version: 3.2.0
Embedded Server: Tomcat 10.1.16
Context Path: /api
Port: 8080
```

---

## 下一步行动

### 优先级 P0（必须立即执行）

- [ ] **查询数据库表结构**
  - 连接到 PostgreSQL 数据库
  - 导出 `workflow_runs` 和 `workflow_node_executions` 表结构
  - 对比 Java 实体类字段

- [ ] **修复字段映射问题**
  - 根据实际表结构修改实体类
  - 删除或映射不存在的字段
  - 重新编译测试

- [ ] **验证基础功能**
  - 测试工作流列表查询
  - 测试工作流详情查询
  - 确保数据库操作正常

### 优先级 P1（尽快完成）

- [ ] **完成工作流执行测试**
  - 解决 JSON 反序列化问题
  - 测试简单工作流（start -> end）
  - 测试复杂工作流（包含 LLM/Code 节点）

- [ ] **添加健康检查**
  - 实现 `/health` 端点
  - 验证数据库连接状态
  - 返回应用版本信息

- [ ] **改进错误处理**
  - 实现全局异常处理
  - 返回友好的错误信息
  - 记录详细的错误日志

### 优先级 P2（功能增强）

- [ ] **实现 Service API**
  - 按照 `IMPLEMENTATION_PLAN.md` 逐步实施
  - 实现 Bearer Token 认证
  - 支持多种响应模式

---

## 测试总结

**成功的部分：** ✅
1. Java 17 环境配置成功
2. Spring Boot 应用正常启动
3. 数据库连接正常建立
4. JPA / Hibernate 正确初始化
5. 基础架构搭建完成

**失败的部分：** ❌
1. 数据库表结构与实体类不匹配
2. 工作流查询 API 无法使用
3. 工作流执行 API 尚未完整测试

**建议：** 💡

当前项目具备良好的基础架构，主要问题是**数据模型不匹配**。建议：

1. **立即行动：** 查询数据库实际表结构，修复字段映射
2. **验证功能：** 完成基础 CRUD 操作的测试
3. **逐步迁移：** 按照实施计划文档逐步添加新功能

---

**报告生成时间：** 2026-01-29 15:52  
**测试执行人：** AI Assistant  
**文档版本：** v1.0
