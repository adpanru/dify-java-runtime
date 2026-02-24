package com.dify.service.workflow;

import com.dify.core.workflow.WorkflowEngine;
import com.dify.core.workflow.nodes.base.Node;
import com.dify.dto.AccountDTO;
import com.dify.dto.WorkflowNodeExecutionDTO;
import com.dify.dto.WorkflowRunDTO;
import com.dify.dto.WorkflowRunDetailDTO;
import com.dify.model.Account;
import com.dify.model.Workflow;
import com.dify.model.WorkflowNodeExecution;
import com.dify.model.WorkflowRun;
import com.dify.model.enums.WorkflowRunTriggeredFrom;
import com.dify.repository.AccountRepository;
import com.dify.repository.workflow.WorkflowNodeExecutionRepository;
import com.dify.repository.workflow.WorkflowRunRepository;
import com.dify.utils.InfiniteScrollPagination;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Workflow run service
 * Corresponding to Python implementation: WorkflowRunService
 */
@Service
public class WorkflowRunService {

    private static final Logger logger = LoggerFactory.getLogger(WorkflowRunService.class);

    private final WorkflowRunRepository workflowRunRepository;
    private final WorkflowNodeExecutionRepository workflowNodeExecutionRepository;
    private final AccountRepository accountRepository;
    private final WorkflowService workflowService;
    private final ObjectMapper objectMapper;

    @Autowired
    public WorkflowRunService(
            WorkflowRunRepository workflowRunRepository,
            WorkflowNodeExecutionRepository workflowNodeExecutionRepository,
            AccountRepository accountRepository,
            WorkflowService workflowService
    ) {
        this.workflowRunRepository = workflowRunRepository;
        this.workflowNodeExecutionRepository = workflowNodeExecutionRepository;
        this.accountRepository = accountRepository;
        this.workflowService = workflowService;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Get advanced chat app workflow run list
     * Only return triggered_from == advanced_chat
     * @param appId app id
     * @param lastId last id
     * @param limit limit
     * @return infinite scroll pagination
     */
    public InfiniteScrollPagination<WorkflowRun> getPaginateAdvancedChatWorkflowRuns(
            UUID appId,
            UUID lastId,
            int limit
    ) {
        String triggeredFrom = WorkflowRunTriggeredFrom.ADVANCED_CHAT.getValue();
        return getPaginateWorkflowRuns(appId, lastId, limit, triggeredFrom);
    }

    /**
     * Get debug workflow run list
     * Only return triggered_from == debugging
     * @param appId app id
     * @param lastId last id
     * @param limit limit
     * @return infinite scroll pagination
     */
    public InfiniteScrollPagination<WorkflowRun> getPaginateWorkflowRuns(
            UUID appId,
            UUID lastId,
            int limit
    ) {
        String triggeredFrom = WorkflowRunTriggeredFrom.DEBUGGING.getValue();
        return getPaginateWorkflowRuns(appId, lastId, limit, triggeredFrom);
    }

    /**
     * Get workflow run list
     * @param appId app id
     * @param lastId last id
     * @param limit limit
     * @param triggeredFrom triggered from
     * @return infinite scroll pagination
     */
    private InfiniteScrollPagination<WorkflowRun> getPaginateWorkflowRuns(
            UUID appId,
            UUID lastId,
            int limit,
            String triggeredFrom
    ) {
        List<WorkflowRun> workflowRuns;
        boolean hasMore = false;

        if (lastId != null) {
            Optional<WorkflowRun> lastWorkflowRun = workflowRunRepository.findByAppIdAndId(appId, lastId);
            if (lastWorkflowRun.isEmpty()) {
                throw new IllegalArgumentException("Last workflow run not exists");
            }

            workflowRuns = workflowRunRepository.findByAppIdAndTriggeredFromAndCreatedAtLessThanAndIdNotOrderByCreatedAtDesc(
                    appId,
                    triggeredFrom,
                    lastWorkflowRun.get().getCreatedAt(),
                    lastId,
                    limit
            );
        } else {
            workflowRuns = workflowRunRepository.findByAppIdAndTriggeredFromOrderByCreatedAtDesc(
                    appId,
                    triggeredFrom,
                    limit
            );
        }

        if (workflowRuns.size() == limit) {
            WorkflowRun lastWorkflowRun = workflowRuns.get(workflowRuns.size() - 1);
            long restCount = workflowRunRepository.countByAppIdAndTriggeredFromAndCreatedAtLessThanAndIdNot(
                    appId,
                    triggeredFrom,
                    lastWorkflowRun.getCreatedAt(),
                    lastWorkflowRun.getId()
            );
            hasMore = restCount > 0;
        }

        return new InfiniteScrollPagination<>(workflowRuns, limit, hasMore);
    }

    /**
     * Get workflow run detail
     * @param appId app id
     * @param runId run id
     * @return workflow run
     */
    public Optional<WorkflowRun> getWorkflowRun(
            UUID appId,
            UUID runId
    ) {
        Optional<WorkflowRun> workflowRunOpt = workflowRunRepository.findByAppIdAndId(appId, runId);
        if (workflowRunOpt.isEmpty()) {
            return workflowRunOpt;
        }
        
        WorkflowRun workflowRun = workflowRunOpt.get();
        
        // Load workflow graph if not present
        if (workflowRun.getGraph() == null || workflowRun.getGraph().isEmpty() || "{}".equals(workflowRun.getGraph())) {
            try {
                Optional<Workflow> workflowOpt = workflowService.getDraftWorkflow(workflowRun.getTenantId(), workflowRun.getAppId());
                if (workflowOpt.isPresent() && workflowOpt.get().getGraph() != null) {
                    workflowRun.setGraph(workflowOpt.get().getGraph());
                }
            } catch (Exception e) {
                logger.warn("Failed to load workflow graph for workflow run: {}", runId, e);
            }
        }
        
        return Optional.of(workflowRun);
    }
    
    /**
     * Get workflow run detail as DTO
     * @param appId app id
     * @param runId run id
     * @return workflow run detail DTO
     */
    public Optional<WorkflowRunDetailDTO> getWorkflowRunDetail(UUID appId, UUID runId) {
        Optional<WorkflowRun> workflowRunOpt = getWorkflowRun(appId, runId);
        if (workflowRunOpt.isEmpty()) {
            return Optional.empty();
        }
        
        WorkflowRun workflowRun = workflowRunOpt.get();
        
        // Get account info
        AccountDTO accountDTO = null;
        if ("account".equals(workflowRun.getCreatedByRole()) && workflowRun.getCreatedBy() != null) {
            accountDTO = accountRepository.findById(workflowRun.getCreatedBy())
                .map(AccountDTO::fromEntity)
                .orElse(null);
        }
        
        return Optional.of(WorkflowRunDetailDTO.fromEntity(workflowRun, accountDTO));
    }

    /**
     * Get workflow run node execution list
     * @param appId app id
     * @param runId run id
     * @return list of workflow node executions
     */
    public List<WorkflowNodeExecution> getWorkflowRunNodeExecutions(
            UUID appId,
            UUID runId
    ) {
        Optional<WorkflowRun> workflowRun = workflowRunRepository.findByAppIdAndId(appId, runId);
        if (workflowRun.isEmpty()) {
            return List.of();
        }

        return workflowNodeExecutionRepository.findByAppIdAndWorkflowRunIdOrderByIndexDesc(
                appId,
                runId
        );
    }

    /**
     * Get workflow run node executions as DTO list (with created_by_account, inputs/outputs as object)
     * @param appId app id
     * @param runId run id
     * @return list of workflow node execution DTOs
     */
    public List<WorkflowNodeExecutionDTO> getWorkflowRunNodeExecutionsAsDTO(UUID appId, UUID runId) {
        List<WorkflowNodeExecution> list = getWorkflowRunNodeExecutions(appId, runId);
        return list.stream()
            .map(ne -> {
                AccountDTO accountDTO = null;
                if ("account".equals(ne.getCreatedByRole()) && ne.getCreatedBy() != null) {
                    accountDTO = accountRepository.findById(ne.getCreatedBy())
                        .map(AccountDTO::fromEntity)
                        .orElse(null);
                }
                return WorkflowNodeExecutionDTO.fromEntity(ne, accountDTO);
            })
            .collect(java.util.stream.Collectors.toList());
    }

    /**
     * Execute workflow
     * @param workflowRun workflow run
     * @param nodes map of node id to node
     * @param startNodeId start node id
     * @param inputs workflow inputs
     * @return executed workflow run
     */
    public WorkflowRun executeWorkflow(
            WorkflowRun workflowRun,
            Map<String, Node> nodes,
            String startNodeId,
            Map<String, Object> inputs
    ) {
        // Create workflow engine
        WorkflowEngine workflowEngine = new WorkflowEngine(nodes, startNodeId);

        // Collect node executions for persistence
        java.util.List<WorkflowNodeExecution> nodeExecutions = new java.util.ArrayList<>();

        // Execute workflow
        WorkflowRun executedWorkflowRun = workflowEngine.execute(workflowRun, inputs, nodeExecutions);

        // Save workflow run
        workflowRunRepository.save(executedWorkflowRun);

        // Save node executions so GET /workflow-runs/{runId}/node-executions returns data
        for (WorkflowNodeExecution ne : nodeExecutions) {
            workflowNodeExecutionRepository.save(ne);
        }

        return executedWorkflowRun;
    }

    /**
     * Execute workflow from database
     * @param tenantId tenant id
     * @param appId app id
     * @param triggeredFrom triggered from
     * @param inputs workflow inputs
     * @return executed workflow run
     */
    public WorkflowRun executeWorkflowFromDatabase(
            UUID tenantId,
            UUID appId,
            String triggeredFrom,
            Map<String, Object> inputs
    ) {
        try {
            // 硬编码的用户ID (潘基业)
            UUID hardcodedUserId = UUID.fromString("be72036f-492c-45d4-af4c-42f68b5ed0f7");

            // Get draft workflow from database
            Optional<Workflow> workflowOpt = workflowService.getDraftWorkflow(tenantId, appId);
            if (workflowOpt.isEmpty()) {
                throw new IllegalArgumentException("Draft workflow not found for app: " + appId);
            }
            
            Workflow workflow = workflowOpt.get();
            logger.info("Found draft workflow: {}", workflow.getId());

            // Parse workflow nodes from graph
            Map<String, Node> nodes = workflowService.parseWorkflowNodes(workflow);
            logger.info("Parsed {} nodes from workflow graph", nodes.size());

            // Get start node id
            String startNodeId = workflowService.getStartNodeId(workflow);
            logger.info("Start node id: {}", startNodeId);

            // Create workflow run
            WorkflowRun workflowRun = new WorkflowRun();
            workflowRun.setId(UUID.randomUUID());
            workflowRun.setAppId(appId);
            workflowRun.setTenantId(tenantId);
            workflowRun.setWorkflowId(workflow.getId());
            workflowRun.setType(workflow.getType());
            workflowRun.setTriggeredFrom(triggeredFrom);
            workflowRun.setVersion("draft");
            workflowRun.setGraph(workflow.getGraph()); // Save workflow graph for detail query
            workflowRun.setStatus("running");
            workflowRun.setCreatedByRole("account");
            workflowRun.setCreatedBy(hardcodedUserId);
            workflowRun.setCreatedAt(java.time.LocalDateTime.now());
            workflowRun.setInputs(objectMapper.writeValueAsString(inputs));

            // Execute workflow
            WorkflowRun executedWorkflowRun = executeWorkflow(
                    workflowRun,
                    nodes,
                    startNodeId,
                    inputs
            );

            logger.info("Workflow execution completed: {}", executedWorkflowRun.getId());
            return executedWorkflowRun;
        } catch (Exception e) {
            logger.error("Failed to execute workflow from database", e);
            throw new RuntimeException("Failed to execute workflow: " + e.getMessage(), e);
        }
    }

    /**
     * Convert WorkflowRun to WorkflowRunDTO
     * @param workflowRun workflow run
     * @return workflow run DTO
     */
    public WorkflowRunDTO convertToDTO(WorkflowRun workflowRun) {
        AccountDTO accountDTO = null;
        
        if ("account".equals(workflowRun.getCreatedByRole()) && workflowRun.getCreatedBy() != null) {
            Optional<Account> account = accountRepository.findById(workflowRun.getCreatedBy());
            accountDTO = account.map(AccountDTO::fromEntity).orElse(null);
        }
        
        return WorkflowRunDTO.fromEntity(workflowRun, accountDTO);
    }
}
