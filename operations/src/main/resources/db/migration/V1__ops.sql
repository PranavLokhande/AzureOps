create table telemetry (
 event_id uuid primary key, source text not null, namespace text not null, workload text not null, uid text not null,
 observed_at timestamptz not null, cpu_millis double precision, memory_mib double precision,
 ready boolean not null, restarts int not null, phase text not null
);
create index telemetry_uid_time on telemetry(uid, observed_at desc);
create index telemetry_time on telemetry(observed_at desc);
create table workload_latest (
 uid text primary key, source text not null, namespace text not null, workload text not null, observed_at timestamptz not null,
 cpu_millis double precision, memory_mib double precision, ready boolean not null, restarts int not null, phase text not null
);
create table incidents (
 id uuid primary key, uid text not null references workload_latest(uid), reason text not null, severity text not null,
 status text not null check(status in ('OPEN','ACKNOWLEDGED','RESOLVED')), opened_at timestamptz not null,
 updated_at timestamptz not null, resolved_at timestamptz, acknowledged_by text
);
create unique index one_active_incident on incidents(uid) where status in ('OPEN','ACKNOWLEDGED');
create index incident_updated on incidents(updated_at desc);
create table incident_history (
 id bigserial primary key, incident_id uuid not null references incidents(id), action text not null, actor text not null, happened_at timestamptz not null default now()
);
create table dead_letters (
 record_id text primary key, received_at timestamptz not null default now()
);
