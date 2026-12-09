package com.jobengine.job_engine.worker;



import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.UUID;

@Component
public class WorkerIdentity {

    private final String id;
    private final String host;

    public WorkerIdentity(@Value("${jobengine.worker.id:}") String configuredId) {
        this.id = configuredId.isBlank()
                ? "worker-" + UUID.randomUUID().toString().substring(0, 8)
                : configuredId;
        this.host = resolveHost();
    }

    public String id() {
        return id;
    }

    public String host() {
        return host;
    }

    private static String resolveHost() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException ex) {
            return "unknown";
        }
    }
}