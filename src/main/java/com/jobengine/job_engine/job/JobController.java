
package com.jobengine.job_engine.job;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;
import java.util.UUID;

@Tag(name = "Jobs", description = "Submit, inspect and cancel jobs")
@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @Operation(
            summary = "Submit a job",
            description = "Stores the job as PENDING and returns immediately; it runs later. "
                    + "Send an Idempotency-Key header to make retries safe: repeating the same key "
                    + "with the same request returns the original job instead of creating a second one."
    )
    @ApiResponse(responseCode = "202", description = "Job accepted (newly created)")
    @ApiResponse(responseCode = "200", description = "Idempotent replay: the job already existed (header Idempotent-Replayed: true)")
    @ApiResponse(responseCode = "400", description = "Invalid request, or invalid Idempotency-Key")
    @ApiResponse(responseCode = "409", description = "The Idempotency-Key was already used with a different request")
    @PostMapping
    public ResponseEntity<JobResponse> submitJob(
            @Parameter(description = "Client-generated unique key (1 to 100 characters) for safe retries")
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody JobRequest request) {

        SubmissionResult result = jobService.submitJob(request, idempotencyKey);
        JobResponse body = JobResponse.from(result.job());

        if (result.created()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
        }

        return ResponseEntity.ok()
                .header("Idempotent-Replayed", "true")
                .body(body);
    }

    @Operation(summary = "Get one job by id")
    @GetMapping("/{id}")
    public JobResponse getJob(@PathVariable UUID id) {
        return JobResponse.from(jobService.getJob(id));
    }

    @Operation(summary = "List jobs, newest first, optionally filtered by status")
    @GetMapping
    public List<JobResponse> listJobs(
            @RequestParam(required = false) JobStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        return jobService.listJobs(status, page, size).stream()
                .map(JobResponse::from)
                .toList();
    }

    @Operation(
            summary = "Cancel a job that has not started running",
            description = "Only PENDING or QUEUED jobs can be cancelled. Cancelling twice is harmless."
    )
    @PostMapping("/{id}/cancel")
    public JobResponse cancelJob(@PathVariable UUID id) {
        return JobResponse.from(jobService.cancelJob(id));
    }
}
