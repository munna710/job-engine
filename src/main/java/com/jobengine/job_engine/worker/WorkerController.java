package com.jobengine.job_engine.worker;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/workers")
public class WorkerController {

    private final WorkerRegistryService service;

    public WorkerController(WorkerRegistryService service) {
        this.service = service;
    }

    @GetMapping
    public List<WorkerResponse> listWorkers() {
        return service.listWorkers();
    }
}