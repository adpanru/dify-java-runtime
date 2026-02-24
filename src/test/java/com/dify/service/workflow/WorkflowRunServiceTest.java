package com.dify.service.workflow;

import com.dify.core.workflow.nodes.code.CodeNode;
import com.dify.model.WorkflowRun;
import com.dify.model.enums.WorkflowRunTriggeredFrom;
import com.dify.repository.workflow.WorkflowRunRepository;
import com.dify.utils.InfiniteScrollPagination;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Workflow run service test
 */
class WorkflowRunServiceTest {

    @Mock
    private WorkflowRunRepository workflowRunRepository;

    @InjectMocks
    private WorkflowRunService workflowRunService;

    private UUID appId;
    private UUID runId;
    private UUID lastId;
    private WorkflowRun workflowRun;
    private WorkflowRun lastWorkflowRun;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        appId = UUID.randomUUID();
        runId = UUID.randomUUID();
        lastId = UUID.randomUUID();

        workflowRun = new WorkflowRun();
        workflowRun.setId(runId);
        workflowRun.setAppId(appId);
        workflowRun.setTriggeredFromEnum(WorkflowRunTriggeredFrom.DEBUGGING);
        workflowRun.setCreatedAt(LocalDateTime.now());

        lastWorkflowRun = new WorkflowRun();
        lastWorkflowRun.setId(lastId);
        lastWorkflowRun.setAppId(appId);
        lastWorkflowRun.setTriggeredFromEnum(WorkflowRunTriggeredFrom.DEBUGGING);
        lastWorkflowRun.setCreatedAt(LocalDateTime.now().minusHours(1));
    }

    @Test
    void testGetPaginateWorkflowRunsWithoutLastId() {
        int limit = 20;
        List<WorkflowRun> workflowRuns = new ArrayList<>();
        workflowRuns.add(workflowRun);

        when(workflowRunRepository.findByAppIdAndTriggeredFromOrderByCreatedAtDesc(
                appId, WorkflowRunTriggeredFrom.DEBUGGING.getValue(), limit
        )).thenReturn(workflowRuns);

        InfiniteScrollPagination<WorkflowRun> pagination = workflowRunService.getPaginateWorkflowRuns(appId, null, limit);

        assertNotNull(pagination);
        assertEquals(workflowRuns, pagination.getData());
        assertEquals(limit, pagination.getLimit());
        assertFalse(pagination.isHasMore());

        verify(workflowRunRepository, times(1)).findByAppIdAndTriggeredFromOrderByCreatedAtDesc(
                appId, WorkflowRunTriggeredFrom.DEBUGGING.getValue(), limit
        );
    }

    @Test
    void testGetPaginateWorkflowRunsWithLastId() {
        int limit = 20;
        List<WorkflowRun> workflowRuns = new ArrayList<>();
        workflowRuns.add(workflowRun);

        when(workflowRunRepository.findByAppIdAndId(appId, lastId)).thenReturn(Optional.of(lastWorkflowRun));
        when(workflowRunRepository.findByAppIdAndTriggeredFromAndCreatedAtLessThanAndIdNotOrderByCreatedAtDesc(
                appId, WorkflowRunTriggeredFrom.DEBUGGING.getValue(),
                lastWorkflowRun.getCreatedAt(), lastId, limit
        )).thenReturn(workflowRuns);

        InfiniteScrollPagination<WorkflowRun> pagination = workflowRunService.getPaginateWorkflowRuns(appId, lastId, limit);

        assertNotNull(pagination);
        assertEquals(workflowRuns, pagination.getData());
        assertEquals(limit, pagination.getLimit());
        assertFalse(pagination.isHasMore());

        verify(workflowRunRepository, times(1)).findByAppIdAndId(appId, lastId);
        verify(workflowRunRepository, times(1)).findByAppIdAndTriggeredFromAndCreatedAtLessThanAndIdNotOrderByCreatedAtDesc(
                appId, WorkflowRunTriggeredFrom.DEBUGGING.getValue(),
                lastWorkflowRun.getCreatedAt(), lastId, limit
        );
    }

    @Test
    void testGetPaginateWorkflowRunsWithLastIdNotFound() {
        int limit = 20;

        when(workflowRunRepository.findByAppIdAndId(appId, lastId)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> {
            workflowRunService.getPaginateWorkflowRuns(appId, lastId, limit);
        });

        verify(workflowRunRepository, times(1)).findByAppIdAndId(appId, lastId);
    }

    @Test
    void testGetWorkflowRun() {
        when(workflowRunRepository.findByAppIdAndId(appId, runId)).thenReturn(Optional.of(workflowRun));

        Optional<WorkflowRun> result = workflowRunService.getWorkflowRun(appId, runId);

        assertTrue(result.isPresent());
        assertEquals(workflowRun, result.get());

        verify(workflowRunRepository, times(1)).findByAppIdAndId(appId, runId);
    }

    @Test
    void testGetWorkflowRunNotFound() {
        when(workflowRunRepository.findByAppIdAndId(appId, runId)).thenReturn(Optional.empty());

        Optional<WorkflowRun> result = workflowRunService.getWorkflowRun(appId, runId);

        assertFalse(result.isPresent());

        verify(workflowRunRepository, times(1)).findByAppIdAndId(appId, runId);
    }

    @Test
    void testExecuteWorkflow() {
        // Create workflow run
        WorkflowRun workflowRun = new WorkflowRun();
        workflowRun.setId(runId);
        workflowRun.setAppId(appId);
        workflowRun.setTenantId(UUID.randomUUID());
        workflowRun.setTriggeredFromEnum(WorkflowRunTriggeredFrom.DEBUGGING);
        workflowRun.setCreatedAt(LocalDateTime.now());

        // Create nodes
        java.util.List<CodeNode.CodeVariable> variables = new java.util.ArrayList<>();
        java.util.Map<String, CodeNode.OutputConfig> outputs = new java.util.HashMap<>();
        CodeNode codeNode = new CodeNode(
                "node1",
                "Test Code Node",
                "Test code node description",
                "python3",
                "def main():\n    return {}",
                variables,
                outputs,
                null
        );
        Map<String, com.dify.core.workflow.nodes.base.Node> nodes = new HashMap<>();
        nodes.put("node1", codeNode);

        // Create inputs
        Map<String, Object> inputs = new HashMap<>();
        inputs.put("test", "value");

        // Set up mock
        when(workflowRunRepository.save(any(WorkflowRun.class))).thenReturn(workflowRun);

        // Execute workflow
        WorkflowRun executedWorkflowRun = workflowRunService.executeWorkflow(
                workflowRun,
                nodes,
                "node1",
                inputs
        );

        // Verify result
        assertNotNull(executedWorkflowRun);
        assertEquals(workflowRun.getId(), executedWorkflowRun.getId());

        // Verify save was called
        verify(workflowRunRepository, times(1)).save(workflowRun);
    }
}
