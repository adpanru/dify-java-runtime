# 测试当前 Java 实现的 API

## 当前实现的接口

**端点：** `POST /apps/{appId}/workflow-runs/execute`

**说明：** 这是内部 Console API，不是公开的 Service API。需要提供完整的工作流节点配置。

---

## 测试步骤

### 1. 启动应用

```bash
cd /path/to/dify-java-runtime
java -jar target/dify-java-runtime-1.0.0-SNAPSHOT.jar
```

等待启动完成，看到日志：
```
Started DifyJavaApplication in X.XXX seconds
```

---

### 2. 测试简单工作流（Code 节点）

**curl 命令：**

```bash
curl --location 'http://localhost:8080/api/apps/00000000-0000-0000-0000-000000000001/workflow-runs/execute' \
--header 'Content-Type: application/json' \
--data '{
    "tenantId": "00000000-0000-0000-0000-000000000001",
    "triggeredFrom": "debugging",
    "inputs": {
        "input1": "Hello World"
    },
    "nodes": {
        "start": {
            "id": "start",
            "title": "Start",
            "type": "start",
            "data": {}
        },
        "code_1": {
            "id": "code_1",
            "title": "Code Executor",
            "type": "code",
            "data": {
                "code": "def main(input1: str) -> dict:\n    result = input1.upper()\n    return {\"output\": result}",
                "code_language": "python",
                "variables": [
                    {
                        "variable": "input1",
                        "value_selector": ["sys", "input1"]
                    }
                ],
                "outputs": {
                    "output": {
                        "type": "string",
                        "children": null
                    }
                }
            }
        },
        "end": {
            "id": "end",
            "title": "End",
            "type": "end",
            "data": {}
        }
    },
    "startNodeId": "start"
}'
```

**Windows PowerShell 版本：**

```powershell
$body = @'
{
    "tenantId": "00000000-0000-0000-0000-000000000001",
    "triggeredFrom": "debugging",
    "inputs": {
        "input1": "Hello World"
    },
    "nodes": {
        "start": {
            "id": "start",
            "title": "Start",
            "type": "start",
            "data": {}
        },
        "code_1": {
            "id": "code_1",
            "title": "Code Executor",
            "type": "code",
            "data": {
                "code": "def main(input1: str) -> dict:\n    result = input1.upper()\n    return {\"output\": result}",
                "code_language": "python",
                "variables": [
                    {
                        "variable": "input1",
                        "value_selector": ["sys", "input1"]
                    }
                ],
                "outputs": {
                    "output": {
                        "type": "string",
                        "children": null
                    }
                }
            }
        },
        "end": {
            "id": "end",
            "title": "End",
            "type": "end",
            "data": {}
        }
    },
    "startNodeId": "start"
}
'@

Invoke-RestMethod -Uri 'http://localhost:8080/api/apps/00000000-0000-0000-0000-000000000001/workflow-runs/execute' `
    -Method Post `
    -ContentType 'application/json' `
    -Body $body
```

**预期响应：**

```json
{
    "id": "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx",
    "tenantId": "00000000-0000-0000-0000-000000000001",
    "appId": "00000000-0000-0000-0000-000000000001",
    "workflowId": null,
    "triggeredFrom": "debugging",
    "status": "succeeded",
    "inputs": "{\"input1\":\"Hello World\"}",
    "outputs": "{\"output\":\"HELLO WORLD\"}",
    "error": null,
    "startedAt": "2026-01-29T15:30:00",
    "completedAt": "2026-01-29T15:30:01",
    "createdAt": "2026-01-29T15:30:00",
    "updatedAt": "2026-01-29T15:30:01"
}
```

---

### 3. 测试获取工作流列表

**curl 命令：**

```bash
curl --location 'http://localhost:8080/api/apps/00000000-0000-0000-0000-000000000001/workflow-runs?limit=10'
```

**PowerShell 版本：**

```powershell
Invoke-RestMethod -Uri 'http://localhost:8080/api/apps/00000000-0000-0000-0000-000000000001/workflow-runs?limit=10' `
    -Method Get
```

**预期响应：**

```json
{
    "data": [
        {
            "id": "...",
            "status": "succeeded",
            "inputs": "...",
            "outputs": "...",
            "createdAt": "..."
        }
    ],
    "limit": 10,
    "hasMore": false
}
```

---

### 4. 测试获取工作流详情

**curl 命令：**

```bash
curl --location 'http://localhost:8080/api/apps/{appId}/workflow-runs/{runId}'
```

替换 `{appId}` 和 `{runId}` 为实际值。

---

## 与 Python API 的差异

| 特性 | Python API | 当前 Java 实现 |
|------|-----------|---------------|
| **路由** | `POST /v1/workflows/run` | `POST /apps/{appId}/workflow-runs/execute` |
| **认证** | Bearer Token | 无（需要配置） |
| **工作流定义** | 从数据库加载 | 从请求体传入 |
| **用户参数** | `user` 字段 | `tenantId` 字段 |
| **响应模式** | blocking/streaming/async | 仅 blocking |

---

## 测试注意事项

1. **UUID 格式**
   - `appId` 必须是有效的 UUID 格式
   - 当前实现不验证 appId 是否存在于数据库

2. **工作流节点配置**
   - 必须提供完整的 nodes 配置
   - nodes 对象的 key 是节点 ID
   - 每个节点必须包含 id, title, type, data 字段

3. **数据库依赖**
   - 工作流执行结果会保存到数据库
   - 需要确保数据库连接正常（10.40.194.30:5432）

4. **端口和路径**
   - 应用端口：8080
   - 上下文路径：/api
   - 完整基础路径：`http://localhost:8080/api`

---

## 简化测试脚本

创建一个测试脚本文件：

**test-workflow.sh (Linux/Mac)**

```bash
#!/bin/bash

APP_ID="00000000-0000-0000-0000-000000000001"
BASE_URL="http://localhost:8080/api"

echo "Testing Workflow Execution API..."

curl -X POST "${BASE_URL}/apps/${APP_ID}/workflow-runs/execute" \
  -H "Content-Type: application/json" \
  -d '{
    "tenantId": "00000000-0000-0000-0000-000000000001",
    "triggeredFrom": "debugging",
    "inputs": {"test": "value"},
    "nodes": {
      "start": {"id": "start", "title": "Start", "type": "start", "data": {}},
      "end": {"id": "end", "title": "End", "type": "end", "data": {}}
    },
    "startNodeId": "start"
  }' | jq .

echo -e "\n\nTesting Workflow List API..."

curl -X GET "${BASE_URL}/apps/${APP_ID}/workflow-runs?limit=5" | jq .
```

**test-workflow.ps1 (Windows)**

```powershell
$AppId = "00000000-0000-0000-0000-000000000001"
$BaseUrl = "http://localhost:8080/api"

Write-Host "Testing Workflow Execution API..." -ForegroundColor Green

$executeBody = @{
    tenantId = "00000000-0000-0000-0000-000000000001"
    triggeredFrom = "debugging"
    inputs = @{ test = "value" }
    nodes = @{
        start = @{ id = "start"; title = "Start"; type = "start"; data = @{} }
        end = @{ id = "end"; title = "End"; type = "end"; data = @{} }
    }
    startNodeId = "start"
} | ConvertTo-Json -Depth 10

$result = Invoke-RestMethod -Uri "$BaseUrl/apps/$AppId/workflow-runs/execute" `
    -Method Post `
    -ContentType 'application/json' `
    -Body $executeBody

$result | ConvertTo-Json -Depth 10

Write-Host "`n`nTesting Workflow List API..." -ForegroundColor Green

$list = Invoke-RestMethod -Uri "$BaseUrl/apps/$AppId/workflow-runs?limit=5" -Method Get
$list | ConvertTo-Json -Depth 10
```

---

## 故障排查

### 问题 1：连接被拒绝

**错误：** `Connection refused`

**解决：**
1. 检查应用是否启动：`jps -l | grep dify`
2. 检查端口是否监听：`netstat -ano | findstr :8080`
3. 查看应用日志

### 问题 2：404 Not Found

**错误：** `404 Not Found`

**解决：**
1. 确认 URL 路径正确（包含 `/api` 前缀）
2. 检查 appId 格式是否为 UUID
3. 查看 Controller 日志

### 问题 3：500 Internal Server Error

**错误：** `500 Internal Server Error`

**解决：**
1. 查看应用日志中的异常堆栈
2. 检查数据库连接是否正常
3. 验证请求参数格式是否正确

### 问题 4：数据库连接失败

**错误：** `Connection to 10.40.194.30:5432 refused`

**解决：**
1. 检查网络连通性：`ping 10.40.194.30`
2. 检查 PostgreSQL 是否运行
3. 验证用户名密码是否正确（dify_user / difyai123456）

---

## 下一步

当前实现的 Console API 主要用于内部管理和测试。要实现与 Python 版本兼容的公开 API，需要按照 `IMPLEMENTATION_PLAN.md` 文档逐步实施。

重点任务：
1. 实现 Bearer Token 认证
2. 创建 `/v1/workflows/run` 端点
3. 实现从数据库加载工作流定义
4. 支持多种响应模式
