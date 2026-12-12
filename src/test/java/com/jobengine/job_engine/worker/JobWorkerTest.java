package com.jobengine.job_engine.worker;

import com.jobengine.job_engine.job.JobService;
import com.jobengine.job_engine.queue.RedisJobQueue;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobWorkerTest {

    @Mock
    private JobService jobService;
    @Mock
    private RedisJobQueue jobQueue;

    @Test
    void aRedisFailureDoesNotLeakWorkerThreadPermits() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        // Match the argument order of YOUR JobWorker constructor (IntelliJ shows it with Ctrl+P).
        JobWorker worker = new JobWorker(
                jobService,
                jobQueue,
                meters,
                List.of(),
                4,
                new WorkerIdentity("test-worker")
        );
        when(jobQueue.dequeue()).thenThrow(new IllegalStateException("redis is down"));

        for (int i = 0; i < 10; i++) {
            worker.pollAndDispatch(); // must not throw, and must not keep any permit
        }

        assertThat(meters.get("jobengine.worker.free.threads").gauge().value()).isEqualTo(4.0);
        worker.shutdown();
    }
}