# Architecture and data flow
```mermaid
flowchart LR
  K8S[Kubernetes API + optional Metrics API] --> C[Java collector]
  SIM[Synthetic scenario generator] --> C
  C --> K[Kafka azureops.telemetry]
  K --> O[Kotlin operations consumer]
  O --> PG[(PostgreSQL telemetry / latest / incidents)]
  O --> D[Kafka DLT]
  D --> O
  UI[React + Nginx] --> O
  UI --> C
  C --> P[Prometheus]
  O --> P
  P --> G[Grafana]
  AKS[AKS infrastructure] --> LA[Azure Monitor / Log Analytics]
```
The two collection inputs are mutually exclusive by COLLECTOR_MODE. Azure Monitor is a separate integration configured by Terraform, not a source for the custom dashboard.

## Event lifecycle
```mermaid
sequenceDiagram
  participant C as Java collector
  participant K as Kafka
  participant O as Kotlin operations
  participant P as PostgreSQL
  actor A as Admin
  C->>K: Telemetry event (key=pod UID)
  K->>O: Deliver event
  O->>P: Insert event ID if new
  O->>P: Upsert latest row if newer
  O->>P: Open/update/resolve incident + history
  P-->>O: Commit transaction
  O-->>K: Commit consumer offset
  A->>O: Acknowledge open incident
  O->>P: Set ACKNOWLEDGED + audit history atomically
```
Sample schema: eventId (UUID), source, namespace, workload, uid, observedAt (UTC), cpuMillis, memoryMiB, ready, restarts, phase. Real CPU and memory can be null. CPU thresholds are **absolute millicores** (default 800m = 0.8 core), not CPU percentages; memory defaults 768 MiB. Pod status is readiness condition, not a health probe from the platform. Default priority: pod not ready → high CPU → high memory. One active incident per pod UID, enforced with partial unique index. On reason change, acknowledgement resets and history records change. Healthy sample resolves active incident. Missing metrics cannot establish recovery of the corresponding resource threshold.

## Reliability
At-least-once Kafka processing, keyed by UID. Postgres unique event ID prevents duplicate writes; updates accept only newer timestamps. Row upsert serializes incident changes per UID, transaction bundles latest sample and incident. Kafka retry 3 x 2 seconds before DLT; failure to publish DLT does not recover source record. DLT metadata stored in SQL (not payload). Collector waits for publish ACK; when broker is down, next collection cycle resumes with new samples; it does not buffer lost readings. No exactly-once claim or durable producer spool. A workload becomes stale after 60 seconds without samples; old/deleted pod records and incidents are not automatically deleted or resolved. Inspect stale state manually. Single-broker demo is not highly available.

## Data model
- telemetry: append-only event_id PK; UID/time and global time indexes.
- workload_latest: one row per UID, ordered timestamp.
- incidents: lifecycle OPEN -> ACKNOWLEDGED -> RESOLVED; partial unique index for active state.
- incident_history: audit of open, acknowledgement, rule change and auto-resolve.
- dead_letters: unique Kafka topic/partition/offset identity.

Useful SQL:
```sql
select source, count(*) from workload_latest group by source;
select status, count(*) from incidents group by status;
explain analyze select observed_at,cpu_millis from telemetry
where uid='demo:orders-api' order by observed_at desc limit 60;
```
