package com.jobengine.job_engine.job;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;
import java.util.UUID;

@Tag(name = "Dead letters", description = "Jobs that exhausted their retries, and requeueing them")   // DeadLetterController
@RestController
@RequestMapping("/api/dead-letters")
public class DeadLetterController {

    private final JobService jobService;

    public DeadLetterController(JobService jobService) {
        this.jobService = jobService;
    }

    @GetMapping
    public List<JobResponse> list(@RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return jobService.listJobs(JobStatus.DEAD, page, size).stream()
                .map(JobResponse::from)
                .toList();
    }

    @PostMapping("/{id}/requeue")
    public JobResponse requeue(@PathVariable UUID id,
                               @RequestParam(defaultValue = "3") int extraRetries) {
        int safeExtra = Math.min(Math.max(extraRetries, 0), 10);
        return JobResponse.from(jobService.requeue(id, safeExtra));
    }
}