# Dify Java API 测试脚本
# 使用方法：.\test-api.ps1

$AppId = "46f5528f-bbc4-4c02-bd6a-61b76a879436"
$BaseUrl = "http://localhost:8080/api"

Write-Host "==================================" -ForegroundColor Cyan
Write-Host "Dify Java API 测试脚本" -ForegroundColor Cyan
Write-Host "==================================" -ForegroundColor Cyan
Write-Host ""

# 测试 1：获取工作流列表
Write-Host "[测试 1] 获取工作流运行列表" -ForegroundColor Green
Write-Host "请求: GET $BaseUrl/apps/$AppId/workflow-runs?limit=5" -ForegroundColor Gray

try {
    $response = Invoke-RestMethod -Uri "$BaseUrl/apps/$AppId/workflow-runs?limit=5" -Method Get
    Write-Host "✅ 成功! 返回 $($response.data.Count) 条记录" -ForegroundColor Green
    Write-Host "响应摘要:" -ForegroundColor Yellow
    foreach ($item in $response.data) {
        Write-Host "  - ID: $($item.id)" -ForegroundColor White
        Write-Host "    状态: $($item.status) | 步骤数: $($item.totalSteps) | 耗时: $($item.elapsedTime)s" -ForegroundColor Gray
    }
} catch {
    Write-Host "❌ 失败: $($_.Exception.Message)" -ForegroundColor Red
}

Write-Host ""
Write-Host "----------------------------------" -ForegroundColor Cyan

# 测试 2：获取工作流详情
$RunId = "2b2f7022-1362-4c41-b655-ef313b6e58ad"
Write-Host "[测试 2] 获取工作流运行详情" -ForegroundColor Green
Write-Host "请求: GET $BaseUrl/apps/$AppId/workflow-runs/$RunId" -ForegroundColor Gray

try {
    $response = Invoke-RestMethod -Uri "$BaseUrl/apps/$AppId/workflow-runs/$RunId" -Method Get
    Write-Host "✅ 成功!" -ForegroundColor Green
    Write-Host "详情:" -ForegroundColor Yellow
    Write-Host "  - ID: $($response.id)" -ForegroundColor White
    Write-Host "  - 状态: $($response.status)" -ForegroundColor White
    Write-Host "  - 创建时间: $($response.createdAt)" -ForegroundColor White
    Write-Host "  - 完成时间: $($response.finishedAt)" -ForegroundColor White
    Write-Host "  - 总步骤: $($response.totalSteps)" -ForegroundColor White
    Write-Host "  - 耗时: $($response.elapsedTime)s" -ForegroundColor White
} catch {
    Write-Host "❌ 失败: $($_.Exception.Message)" -ForegroundColor Red
}

Write-Host ""
Write-Host "----------------------------------" -ForegroundColor Cyan

# 测试 3：获取节点执行列表
Write-Host "[测试 3] 获取节点执行列表" -ForegroundColor Green
Write-Host "请求: GET $BaseUrl/apps/$AppId/workflow-runs/$RunId/node-executions" -ForegroundColor Gray

try {
    $response = Invoke-RestMethod -Uri "$BaseUrl/apps/$AppId/workflow-runs/$RunId/node-executions" -Method Get
    Write-Host "✅ 成功! 返回 $($response.Count) 个节点" -ForegroundColor Green
    if ($response.Count -gt 0) {
        Write-Host "节点列表:" -ForegroundColor Yellow
        foreach ($node in $response) {
            Write-Host "  - 节点 $($node.nodeId): $($node.nodeType) - $($node.status)" -ForegroundColor White
        }
    }
} catch {
    Write-Host "❌ 失败: $($_.Exception.Message)" -ForegroundColor Red
}

Write-Host ""
Write-Host "==================================" -ForegroundColor Cyan
Write-Host "测试完成" -ForegroundColor Cyan
Write-Host "==================================" -ForegroundColor Cyan
