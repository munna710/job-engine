package com.jobengine.job_engine.status;

import com.jobengine.job_engine.job.JobService;
import com.jobengine.job_engine.job.JobStatus;
import com.jobengine.job_engine.queue.RedisJobQueue;
import com.jobengine.job_engine.worker.WorkerRegistryService;
import com.jobengine.job_engine.worker.WorkerResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


@Tag(name = "Status", description = "Queue depth, job counts per state and worker counts")
@RestController
@RequestMapping("/api/status")
public class StatusController {

    public record StatusResponse(long queueDepth,
                                 Map<JobStatus, Long> jobsByStatus,
                                 long workersAlive,
                                 long workersTotal) {
    }

    private final JobService jobService;
    private final RedisJobQueue queue;
    private final WorkerRegistryService workers;

    public StatusController(JobService jobService, RedisJobQueue queue, WorkerRegistryService workers) {
        this.jobService = jobService;
        this.queue = queue;
        this.workers = workers;
    }

    @GetMapping
    public StatusResponse status() {
        List<WorkerResponse> all = workers.listWorkers();
        long alive = all.stream().filter(WorkerResponse::alive).count();
        return new StatusResponse(queue.depth(), jobService.countByStatus(), alive, all.size());
    }
}