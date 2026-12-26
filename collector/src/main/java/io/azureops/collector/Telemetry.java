package io.azureops.collector;
import java.time.Instant;
import java.util.UUID;
public record Telemetry(UUID eventId,String source,String namespace,String workload,String uid,Instant observedAt,Double cpuMillis,Double memoryMiB,boolean ready,int restarts,String phase) {}
