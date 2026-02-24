# Dify Java 工作流 API 实施方案

## 项目目标

将 dify-java-runtime 项目改造为完整复制 Python 版 dify_api 的 `/v1/workflows/run` API 功能，实现与原 API 完全兼容的工作流执行服务。

## 项目背景

**当前状态：**
- ✅ 已实现：工作流引擎核心功能（WorkflowEngine）
- ✅ 已实现：数据库实体和 Repository 层（WorkflowRun, WorkflowNodeExecution）
- ✅ 已实现：基础的 Console API（内部管理接口）
- ❌ 缺失：公开的 Service API (`/v1/workflows/run`)
- ❌ 缺失：Bearer Token 认证机制
- ❌ 缺失：EndUser 管理
- ❌ 缺失：多种响应模式（streaming/async）

**目标状态：**
实现与 Python 版本功能对等的 RESTful API，支持：
```bash
curl --location 'http://localhost:8080/api/v1/workflows/run' \
--header 'Authorization: Bearer app-xxx' \
--header 'Content-Type: application/json' \
--data '{
    "inputs": {"ask": "1"},
    "response_mode": "blocking",
    "user": "abc-123"
}'
```

---

## 实施计划

### 阶段 1：数据模型和数据访问层（预计 2-3 天）

#### 任务 1.1：创建 App 相关实体类

**文件位置：** `src/main/java/com/dify/model/`

**需要创建的类：**

1. **App.java**
```java
@Entity
@Table(name = "apps")
public class App {
    @Id
    private UUID id;
    
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    
    @Column(name = "name", nullable = false)
    private String name;
    
    @Column(name = "mode", nullable = false)
    private String mode; // "workflow", "completion", "chat", "advanced-chat"
    
    @Column(name = "status", nullable = false)
    private String status; // "normal", "disabled"
    
    @Column(name = "enable_api", nullable = false)
    private Boolean enableApi;
    
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // ... getters and setters
}
```

2. **ApiToken.java**
```java
@Entity
@Table(name = "api_tokens")
public class ApiToken {
    @Id
    private UUID id;
    
    @Column(name = "app_id", nullable = false)
    private UUID appId;
    
    @Column(name = "type", nullable = false)
    private String type; // "app", "dataset"
    
    @Column(name = "token", nullable = false, unique = true)
    private String token;
    
    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;
    
    // ... getters and setters
}
```

3. **EndUser.java**
```java
@Entity
@Table(name = "end_users")
public class EndUser {
    @Id
    private UUID id;
    
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    
    @Column(name = "app_id", nullable = false)
    private UUID appId;
    
    @Column(name = "session_id", nullable = false)
    private String sessionId;
    
    @Column(name = "external_user_id")
    private String externalUserId;
    
    @Column(name = "name")
    private String name;
    
    @Column(name = "is_anonymous", nullable = false)
    private Boolean isAnonymous;
    
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // ... getters and setters
}
```

4. **Workflow.java**
```java
@Entity
@Table(name = "workflows")
public class Workflow {
    @Id
    private UUID id;
    
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    
    @Column(name = "app_id", nullable = false)
    private UUID appId;
    
    @Column(name = "version", nullable = false)
    private String version;
    
    @Column(name = "graph", columnDefinition = "jsonb")
    private String graph; // 存储节点和边的 JSON 定义
    
    @Column(name = "features", columnDefinition = "jsonb")
    private String features;
    
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // ... getters and setters
}
```

**验收标准：**
- ✅ 所有实体类编译通过
- ✅ 字段映射与数据库表结构一致
- ✅ 添加必要的索引注解（@Index）

---

#### 任务 1.2：创建 Repository 接口

**文件位置：** `src/main/java/com/dify/repository/`

1. **AppRepository.java**
```java
public interface AppRepository extends JpaRepository<App, UUID> {
    Optional<App> findByIdAndStatus(UUID id, String status);
    Optional<App> findByTenantIdAndId(UUID tenantId, UUID id);
}
```

2. **ApiTokenRepository.java**
```java
public interface ApiTokenRepository extends JpaRepository<ApiToken, UUID> {
    Optional<ApiToken> findByTokenAndType(String token, String type);
    
    @Modifying
    @Query("UPDATE ApiToken t SET t.lastUsedAt = :lastUsedAt WHERE t.id = :id")
    void updateLastUsedAt(@Param("id") UUID id, @Param("lastUsedAt") LocalDateTime lastUsedAt);
}
```

3. **EndUserRepository.java**
```java
public interface EndUserRepository extends JpaRepository<EndUser, UUID> {
    Optional<EndUser> findByAppIdAndSessionId(UUID appId, String sessionId);
    Optional<EndUser> findByAppIdAndExternalUserId(UUID appId, String externalUserId);
}
```

4. **WorkflowRepository.java**
```java
public interface WorkflowRepository extends JpaRepository<Workflow, UUID> {
    Optional<Workflow> findByAppIdAndVersion(UUID appId, String version);
    Optional<Workflow> findFirstByAppIdOrderByCreatedAtDesc(UUID appId);
}
```

**验收标准：**
- ✅ Repository 接口编译通过
- ✅ 查询方法命名遵循 Spring Data JPA 规范
- ✅ 自定义查询使用 @Query 注解

---

### 阶段 2：认证和安全层（预计 3-4 天）

#### 任务 2.1：实现 Bearer Token 认证服务

**文件位置：** `src/main/java/com/dify/service/auth/ApiTokenService.java`

```java
@Service
public class ApiTokenService {
    
    @Autowired
    private ApiTokenRepository apiTokenRepository;
    
    @Autowired
    private AppRepository appRepository;
    
    /**
     * 验证 API Token 并返回关联的 App
     */
    public App validateAppToken(String token) {
        // 1. 从数据库查询 token
        ApiToken apiToken = apiTokenRepository
            .findByTokenAndType(token, "app")
            .orElseThrow(() -> new UnauthorizedException("Invalid API token"));
        
        // 2. 更新最后使用时间
        apiTokenRepository.updateLastUsedAt(apiToken.getId(), LocalDateTime.now());
        
        // 3. 查询关联的 App
        App app = appRepository.findById(apiToken.getAppId())
            .orElseThrow(() -> new ForbiddenException("The app no longer exists"));
        
        // 4. 验证 App 状态
        if (!"normal".equals(app.getStatus())) {
            throw new ForbiddenException("The app's status is abnormal");
        }
        
        if (!app.getEnableApi()) {
            throw new ForbiddenException("The app's API service has been disabled");
        }
        
        return app;
    }
}
```

**验收标准：**
- ✅ Token 验证逻辑正确
- ✅ 异常处理完善
- ✅ 添加单元测试

---

#### 任务 2.2：创建认证注解和拦截器

**文件位置：** `src/main/java/com/dify/security/`

1. **@ValidateAppToken 注解**
```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidateAppToken {
    boolean requireUser() default false;
}
```

2. **AppTokenInterceptor.java**
```java
@Component
public class AppTokenInterceptor implements HandlerInterceptor {
    
    @Autowired
    private ApiTokenService apiTokenService;
    
    @Override
    public boolean preHandle(HttpServletRequest request, 
                            HttpServletResponse response, 
                            Object handler) throws Exception {
        
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        
        HandlerMethod handlerMethod = (HandlerMethod) handler;
        ValidateAppToken annotation = handlerMethod.getMethodAnnotation(ValidateAppToken.class);
        
        if (annotation == null) {
            return true;
        }
        
        // 1. 提取 Authorization Header
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new UnauthorizedException("Authorization header must be provided and start with 'Bearer'");
        }
        
        String token = authHeader.substring(7);
        
        // 2. 验证 Token
        App app = apiTokenService.validateAppToken(token);
        
        // 3. 将 App 放入请求属性
        request.setAttribute("app", app);
        
        return true;
    }
}
```

3. **WebMvcConfig.java**
```java
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    
    @Autowired
    private AppTokenInterceptor appTokenInterceptor;
    
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(appTokenInterceptor)
                .addPathPatterns("/v1/**");
    }
}
```

**验收标准：**
- ✅ 拦截器正确拦截 /v1/** 路径
- ✅ Token 验证失败返回 401/403
- ✅ 验证成功后 App 对象可在 Controller 中获取

---

#### 任务 2.3：实现 EndUser 管理服务

**文件位置：** `src/main/java/com/dify/service/user/EndUserService.java`

```java
@Service
public class EndUserService {
    
    @Autowired
    private EndUserRepository endUserRepository;
    
    /**
     * 根据 user_id 创建或更新 EndUser
     */
    public EndUser createOrUpdateEndUser(App app, String userId) {
        // 生成 session_id
        String sessionId = generateSessionId(app.getId(), userId);
        
        // 查找或创建 EndUser
        EndUser endUser = endUserRepository
            .findByAppIdAndSessionId(app.getId(), sessionId)
            .orElse(null);
        
        if (endUser == null) {
            endUser = new EndUser();
            endUser.setId(UUID.randomUUID());
            endUser.setTenantId(app.getTenantId());
            endUser.setAppId(app.getId());
            endUser.setSessionId(sessionId);
            endUser.setExternalUserId(userId);
            endUser.setIsAnonymous(false);
            endUser.setCreatedAt(LocalDateTime.now());
            endUser = endUserRepository.save(endUser);
        }
        
        return endUser;
    }
    
    private String generateSessionId(UUID appId, String userId) {
        String raw = appId.toString() + userId;
        return DigestUtils.sha256Hex(raw);
    }
}
```

**验收标准：**
- ✅ 能正确创建新用户
- ✅ 重复调用返回相同用户
- ✅ session_id 生成逻辑正确

---

### 阶段 3：Service API 控制器（预计 3-4 天）

#### 任务 3.1：创建请求和响应 DTO

**文件位置：** `src/main/java/com/dify/dto/workflow/`

1. **WorkflowRunRequest.java**
```java
@Data
public class WorkflowRunRequest {
    
    @NotNull(message = "inputs is required")
    private Map<String, Object> inputs;
    
    @NotNull(message = "user is required")
    private String user;
    
    private String responseMode = "blocking"; // "blocking" | "streaming" | "async"
    
    private List<FileInfo> files;
    
    @Data
    public static class FileInfo {
        private String type; // "image" | "document"
        private String transferMethod; // "remote_url" | "local_file"
        private String url;
        private String uploadFileId;
    }
}
```

2. **WorkflowRunResponse.java**
```java
@Data
public class WorkflowRunResponse {
    private String workflowRunId;
    private String taskId;
    private Map<String, Object> data;
    private String status; // "succeeded" | "failed" | "running"
    private String error;
    private Long elapsedTime;
    private Integer totalTokens;
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
}
```

3. **AsyncWorkflowRunResponse.java**
```java
@Data
public class AsyncWorkflowRunResponse {
    private String workflowRunId;
    private String status; // "running"
    private String pollingUrl;
}
```

**验收标准：**
- ✅ DTO 字段与 Python API 响应格式一致
- ✅ 添加必要的 validation 注解
- ✅ 使用 Lombok 简化代码

---

#### 任务 3.2：实现 WorkflowRunApi 控制器

**文件位置：** `src/main/java/com/dify/controller/service/api/WorkflowRunApi.java`

```java
@RestController
@RequestMapping("/v1/workflows")
public class WorkflowRunApi {
    
    @Autowired
    private WorkflowRunService workflowRunService;
    
    @Autowired
    private EndUserService endUserService;
    
    /**
     * 执行工作流
     * POST /v1/workflows/run
     */
    @PostMapping("/run")
    @ValidateAppToken
    public ResponseEntity<?> run(
            @RequestBody @Valid WorkflowRunRequest request,
            HttpServletRequest httpRequest
    ) {
        // 1. 从请求属性中获取 App（由拦截器设置）
        App app = (App) httpRequest.getAttribute("app");
        
        // 2. 创建或获取 EndUser
        EndUser endUser = endUserService.createOrUpdateEndUser(app, request.getUser());
        
        // 3. 根据 response_mode 分发处理
        String responseMode = request.getResponseMode();
        
        switch (responseMode) {
            case "blocking":
                return handleBlockingMode(app, endUser, request);
            case "streaming":
                return handleStreamingMode(app, endUser, request);
            case "async":
                return handleAsyncMode(app, endUser, request);
            default:
                throw new BadRequestException("Invalid response_mode: " + responseMode);
        }
    }
    
    /**
     * 获取异步执行结果
     * GET /v1/workflows/run/{workflow_run_id}
     */
    @GetMapping("/run/{workflowRunId}")
    @ValidateAppToken
    public ResponseEntity<WorkflowRunResponse> getWorkflowRun(
            @PathVariable("workflowRunId") UUID workflowRunId,
            HttpServletRequest httpRequest
    ) {
        App app = (App) httpRequest.getAttribute("app");
        
        WorkflowRunResponse response = workflowRunService.getWorkflowRunResult(
            app.getId(), 
            workflowRunId
        );
        
        return ResponseEntity.ok(response);
    }
    
    // ... 实现各个模式的处理方法
}
```

**验收标准：**
- ✅ 路由正确（POST /v1/workflows/run）
- ✅ 认证拦截器生效
- ✅ 请求参数验证正确
- ✅ 支持三种响应模式

---

### 阶段 4：服务层改造（预计 3-4 天）

#### 任务 4.1：改造 WorkflowRunService

**文件位置：** `src/main/java/com/dify/service/workflow/WorkflowRunService.java`

**需要添加的方法：**

```java
/**
 * 执行工作流（Blocking 模式）
 */
public WorkflowRunResponse runWorkflowBlocking(
    App app, 
    EndUser user, 
    Map<String, Object> inputs
) {
    // 1. 加载工作流定义
    Workflow workflow = loadLatestWorkflow(app.getId());
    
    // 2. 解析工作流图
    Map<String, Node> nodes = parseWorkflowGraph(workflow.getGraph());
    String startNodeId = findStartNodeId(nodes);
    
    // 3. 创建 WorkflowRun 记录
    WorkflowRun workflowRun = createWorkflowRun(app, user, inputs);
    
    // 4. 执行工作流
    WorkflowRun executedRun = executeWorkflow(
        workflowRun,
        nodes,
        startNodeId,
        inputs
    );
    
    // 5. 转换为响应格式
    return convertToResponse(executedRun);
}

/**
 * 执行工作流（Async 模式）
 */
@Async
public CompletableFuture<WorkflowRun> runWorkflowAsync(
    UUID workflowRunId,
    App app, 
    EndUser user, 
    Map<String, Object> inputs
) {
    // 异步执行逻辑
    return CompletableFuture.completedFuture(result);
}
```

**验收标准：**
- ✅ 从数据库加载工作流定义
- ✅ 正确解析 JSON 格式的工作流图
- ✅ 异步执行使用线程池

---

#### 任务 4.2：实现工作流图解析器

**文件位置：** `src/main/java/com/dify/core/workflow/WorkflowGraphParser.java`

```java
@Component
public class WorkflowGraphParser {
    
    /**
     * 从 JSON 解析工作流图
     */
    public Map<String, Node> parseGraph(String graphJson) {
        ObjectMapper mapper = new ObjectMapper();
        WorkflowGraph graph = mapper.readValue(graphJson, WorkflowGraph.class);
        
        Map<String, Node> nodes = new HashMap<>();
        
        for (WorkflowGraph.NodeConfig nodeConfig : graph.getNodes()) {
            Node node = createNodeFromConfig(nodeConfig);
            nodes.put(node.getId(), node);
        }
        
        // 设置节点之间的连接关系
        for (WorkflowGraph.Edge edge : graph.getEdges()) {
            Node sourceNode = nodes.get(edge.getSource());
            sourceNode.addNextNodeId(edge.getTarget());
        }
        
        return nodes;
    }
    
    private Node createNodeFromConfig(WorkflowGraph.NodeConfig config) {
        // 根据 node type 创建对应的 Node 实例
        switch (config.getType()) {
            case "start":
                return new StartNode(...);
            case "llm":
                return new LLMNode(...);
            case "code":
                return new CodeNode(...);
            // ... 其他节点类型
            default:
                throw new IllegalArgumentException("Unknown node type: " + config.getType());
        }
    }
}
```

**验收标准：**
- ✅ 正确解析 JSON 格式的工作流图
- ✅ 支持所有节点类型
- ✅ 正确构建节点连接关系

---

### 阶段 5：响应模式实现（预计 4-5 天）

#### 任务 5.1：实现 Blocking 模式

**实现要点：**
- 同步执行工作流
- 等待完成后返回完整结果
- 超时控制（可配置，默认 5 分钟）

```java
private ResponseEntity<WorkflowRunResponse> handleBlockingMode(
    App app, 
    EndUser user, 
    WorkflowRunRequest request
) {
    try {
        WorkflowRunResponse response = workflowRunService.runWorkflowBlocking(
            app, 
            user, 
            request.getInputs()
        );
        return ResponseEntity.ok(response);
    } catch (TimeoutException e) {
        throw new RequestTimeoutException("Workflow execution timeout");
    }
}
```

**验收标准：**
- ✅ 同步返回完整结果
- ✅ 超时处理正确
- ✅ 错误信息完整

---

#### 任务 5.2：实现 Async 模式

**实现要点：**
- 立即返回 202 状态码
- 后台异步执行
- 提供轮询接口

```java
private ResponseEntity<AsyncWorkflowRunResponse> handleAsyncMode(
    App app, 
    EndUser user, 
    WorkflowRunRequest request
) {
    // 1. 预分配 workflow_run_id
    UUID workflowRunId = UUID.randomUUID();
    
    // 2. 异步执行
    workflowRunService.runWorkflowAsync(workflowRunId, app, user, request.getInputs());
    
    // 3. 立即返回
    AsyncWorkflowRunResponse response = new AsyncWorkflowRunResponse();
    response.setWorkflowRunId(workflowRunId.toString());
    response.setStatus("running");
    response.setPollingUrl("/v1/workflows/run/" + workflowRunId);
    
    return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
}
```

**配置异步线程池：**
```java
@Configuration
@EnableAsync
public class AsyncConfig {
    
    @Bean(name = "workflowExecutor")
    public Executor workflowExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(10);
        executor.setMaxPoolSize(50);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("workflow-async-");
        executor.initialize();
        return executor;
    }
}
```

**验收标准：**
- ✅ 立即返回 202 状态码
- ✅ 后台线程正确执行
- ✅ 轮询接口返回最新状态

---

#### 任务 5.3：实现 Streaming 模式

**实现要点：**
- 使用 SSE (Server-Sent Events)
- 实时推送执行进度
- 支持客户端断开重连

```java
private ResponseEntity<SseEmitter> handleStreamingMode(
    App app, 
    EndUser user, 
    WorkflowRunRequest request
) {
    SseEmitter emitter = new SseEmitter(5 * 60 * 1000L); // 5分钟超时
    
    // 异步执行工作流并推送事件
    workflowRunService.runWorkflowStreaming(
        app, 
        user, 
        request.getInputs(),
        new WorkflowEventCallback() {
            @Override
            public void onNodeStart(String nodeId, String nodeName) {
                sendEvent(emitter, "node_started", Map.of(
                    "node_id", nodeId,
                    "node_name", nodeName
                ));
            }
            
            @Override
            public void onNodeFinish(String nodeId, Map<String, Object> output) {
                sendEvent(emitter, "node_finished", Map.of(
                    "node_id", nodeId,
                    "outputs", output
                ));
            }
            
            @Override
            public void onWorkflowFinish(WorkflowRun run) {
                sendEvent(emitter, "workflow_finished", convertToResponse(run));
                emitter.complete();
            }
            
            @Override
            public void onError(Exception e) {
                sendEvent(emitter, "error", Map.of("message", e.getMessage()));
                emitter.completeWithError(e);
            }
        }
    );
    
    return ResponseEntity.ok()
        .header("Content-Type", "text/event-stream")
        .body(emitter);
}

private void sendEvent(SseEmitter emitter, String event, Object data) {
    try {
        emitter.send(SseEmitter.event()
            .name(event)
            .data(data));
    } catch (IOException e) {
        emitter.completeWithError(e);
    }
}
```

**验收标准：**
- ✅ 正确返回 text/event-stream
- ✅ 实时推送节点执行事件
- ✅ 完成时正确关闭连接
- ✅ 错误处理完善

---

### 阶段 6：异常处理和中间件（预计 2 天）

#### 任务 6.1：统一异常处理

**文件位置：** `src/main/java/com/dify/exception/GlobalExceptionHandler.java`

```java
@RestControllerAdvice
public class GlobalExceptionHandler {
    
    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ErrorResponse> handleUnauthorized(UnauthorizedException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(new ErrorResponse("unauthorized", e.getMessage()));
    }
    
    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleForbidden(ForbiddenException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(new ErrorResponse("forbidden", e.getMessage()));
    }
    
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
            .map(FieldError::getDefaultMessage)
            .collect(Collectors.joining(", "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new ErrorResponse("invalid_param", message));
    }
    
    // ... 其他异常处理
}

@Data
class ErrorResponse {
    private String code;
    private String message;
    private Long timestamp = System.currentTimeMillis();
}
```

**验收标准：**
- ✅ 统一的错误响应格式
- ✅ 正确的 HTTP 状态码
- ✅ 详细的错误信息

---

### 阶段 7：测试和文档（预计 3 天）

#### 任务 7.1：编写单元测试

**测试覆盖：**
1. ApiTokenService 测试
2. EndUserService 测试
3. WorkflowGraphParser 测试
4. WorkflowRunService 测试
5. Controller 层集成测试

**示例测试：**
```java
@SpringBootTest
@AutoConfigureMockMvc
class WorkflowRunApiTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @Test
    void testRunWorkflowBlocking() throws Exception {
        mockMvc.perform(post("/v1/workflows/run")
                .header("Authorization", "Bearer app-test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inputs\":{\"ask\":\"1\"},\"response_mode\":\"blocking\",\"user\":\"test-user\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.workflow_run_id").exists())
            .andExpect(jsonPath("$.status").value("succeeded"));
    }
}
```

**验收标准：**
- ✅ 测试覆盖率 > 80%
- ✅ 所有核心功能有测试
- ✅ Mock 外部依赖

---

#### 任务 7.2：编写 API 文档

**使用 Swagger/OpenAPI：**

1. 添加依赖：
```xml
<dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>2.2.0</version>
</dependency>
```

2. 配置 Swagger：
```java
@Configuration
public class OpenApiConfig {
    
    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
            .info(new Info()
                .title("Dify Workflow API")
                .version("1.0")
                .description("Dify 工作流执行 API"))
            .components(new Components()
                .addSecuritySchemes("bearer-token", 
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")));
    }
}
```

3. 在 Controller 中添加注解：
```java
@Operation(summary = "执行工作流", 
           description = "支持 blocking、streaming、async 三种模式")
@ApiResponses({
    @ApiResponse(responseCode = "200", description = "执行成功"),
    @ApiResponse(responseCode = "401", description = "未授权"),
    @ApiResponse(responseCode = "403", description = "禁止访问")
})
@PostMapping("/run")
public ResponseEntity<?> run(...) { ... }
```

**访问文档：** `http://localhost:8080/api/swagger-ui.html`

**验收标准：**
- ✅ API 文档完整
- ✅ 包含请求/响应示例
- ✅ 包含认证说明

---

## 数据库迁移

### 需要的数据库表

确保以下表在沙箱数据库中存在：

1. `apps` - 应用信息
2. `api_tokens` - API Token
3. `end_users` - 终端用户
4. `workflows` - 工作流定义
5. `workflow_runs` - 工作流执行记录（已存在）
6. `workflow_node_executions` - 节点执行记录（已存在）

如果表不存在，需要创建迁移脚本或使用 Hibernate 的 `ddl-auto: update`。

---

## 项目配置

### application.yml 更新

```yaml
spring:
  application:
    name: dify-java-runtime
  
  # 数据库配置
  datasource:
    url: jdbc:postgresql://10.40.194.30:5432/dify
    username: dify_user
    password: difyai123456
    driver-class-name: org.postgresql.Driver
    hikari:
      maximum-pool-size: 20
      minimum-idle: 10
  
  # JPA 配置
  jpa:
    hibernate:
      ddl-auto: none  # 生产环境使用 none
    show-sql: false
  
  # 异步执行配置
  task:
    execution:
      pool:
        core-size: 10
        max-size: 50
        queue-capacity: 100

# 服务器配置
server:
  port: 8080
  servlet:
    context-path: /api

# 工作流配置
workflow:
  execution:
    timeout: 300000  # 5分钟
    async:
      enabled: true
```

---

## 时间估算

| 阶段 | 任务数 | 预计工时（人天） |
|------|--------|-----------------|
| 阶段 1：数据模型 | 2 | 2-3 天 |
| 阶段 2：认证安全 | 3 | 3-4 天 |
| 阶段 3：API 控制器 | 2 | 3-4 天 |
| 阶段 4：服务层改造 | 2 | 3-4 天 |
| 阶段 5：响应模式 | 3 | 4-5 天 |
| 阶段 6：异常处理 | 1 | 2 天 |
| 阶段 7：测试文档 | 2 | 3 天 |
| **总计** | **15** | **20-25 天** |

---

## 风险和依赖

### 技术风险

1. **数据库表结构不匹配**
   - 风险：Python 版本的表结构可能与预期不同
   - 缓解：先查看实际数据库结构，再设计实体类

2. **工作流图格式复杂**
   - 风险：JSON 格式解析困难
   - 缓解：先从数据库导出实际数据，分析格式

3. **SSE 性能问题**
   - 风险：大量并发连接可能导致性能问题
   - 缓解：使用连接池，限制并发数

### 外部依赖

1. 需要访问沙箱数据库（10.40.194.30:5432）
2. 需要有效的 API Token 用于测试
3. 需要 LLM 服务（如果工作流中包含 LLM 节点）

---

## 验收标准

### 功能验收

- [ ] Bearer Token 认证正常工作
- [ ] 用户管理正常工作
- [ ] Blocking 模式返回正确结果
- [ ] Async 模式正常工作，轮询接口返回正确状态
- [ ] Streaming 模式实时推送事件
- [ ] 错误处理正确，返回标准格式
- [ ] API 文档完整可用

### 性能验收

- [ ] Blocking 模式响应时间 < 5 秒（简单工作流）
- [ ] Async 模式立即返回（< 100ms）
- [ ] Streaming 模式事件推送延迟 < 500ms
- [ ] 支持 100 并发请求

### 兼容性验收

- [ ] 与 Python 版本 API 完全兼容
- [ ] curl 测试命令可直接替换 host 使用
- [ ] 响应格式与 Python 版本一致

---

## 后续优化方向

1. **性能优化**
   - 添加 Redis 缓存（App、Workflow 配置）
   - 使用连接池优化数据库访问
   - 实现限流和熔断

2. **功能增强**
   - 支持更多节点类型
   - 支持工作流版本管理
   - 添加监控和日志

3. **运维支持**
   - Docker 镜像构建
   - Kubernetes 部署配置
   - 监控和告警集成

---

## 参考资料

- Python 版本代码：`dify_api/controllers/service_api/app/workflow.py`
- 数据库 Schema：沙箱环境 PostgreSQL
- Spring Boot 文档：https://spring.io/projects/spring-boot
- Hibernate 文档：https://hibernate.org/orm/documentation/

---

**文档版本：** v1.0  
**最后更新：** 2026-01-29  
**负责人：** 开发团队
