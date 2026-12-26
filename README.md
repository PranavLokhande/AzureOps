# AzureOps — Cloud Infrastructure & Application Monitoring Platform

A portfolio-grade cloud-native operations sandbox: Java 21 collector, Kotlin Spring Boot operations service, Kafka streaming, PostgreSQL, React dashboard, Prometheus, Grafana, Azure AKS, ACR, Azure Monitor Container Insights, Helm and Terraform.

Two modes are deliberately distinct:
- **Simulation (Docker Compose):** five synthetic workloads with CPU, memory, readiness and restart samples. Inject demo CPU spikes and readiness failures; acknowledge incidents and observe recovery.
- **Kubernetes (AKS):** namespace-scoped read-only pod collection via Kubernetes API; CPU/memory from Metrics API when available. Never substitute synthetic values for unavailable real measurements. The platform does not restart, delete or deploy applications from the UI.

## Start (Windows PowerShell)
Requirements: Docker Desktop (Linux containers), Compose v2, internet to download images/dependencies, about 8 GB Docker RAM. Extract ZIP, open azureops folder.
```powershell
Copy-Item .env.example .env
docker compose up -d --build
docker compose ps
docker compose logs -f collector operations
```
Open http://localhost:8090 (FinFlow uses 8088, so they can coexist except optional monitoring ports).

| Username | Local password | Access |
|---|---|---|
| admin | admin-demo | Read, acknowledge incidents, change **simulated** scenario |
| viewer | viewer-demo | Read only |

1. Wait for five synthetic workloads to arrive.
2. Open Collector and select CPU spike. On the next poll, orders-api generates high CPU and an incident opens.
3. Open Incidents → Acknowledge; inspect History.
4. Choose Return to normal and wait for another sample. Incident resolves automatically.
5. Try Pod not ready; payments-api becomes unhealthy. Restore normal.
6. Login as viewer; writes are forbidden by backend role enforcement.

Optional monitoring:
```powershell
docker compose --profile monitoring up -d
```
- Prometheus: http://localhost:9090.
- Grafana: http://localhost:3000, local credentials admin / grafana-demo. Open provisioned dashboard **AzureOps Service Telemetry**.
- If VIEWER_PASSWORD changes, update local Prometheus scrape configuration and restart. Defaults only for localhost.

Run automated checks:
```powershell
python scripts/smoke.py
k6 run load/read.js
```
The smoke test expects a clean simulation environment without other operators manipulating scenarios. k6 is an optional read-only load test; no measured performance claims. With Maven 3.9+, Java 21 and Docker, run `mvn -B verify`; with Node 22, run `npm install` and `npm run build` inside dashboard.

Stop: `docker compose down`. Reset data: `docker compose down -v` (destructive; demo only).

## Modules
| Path | Responsibility |
|---|---|
| collector | Java 21 scheduled Kubernetes/simulation collection, authenticated scenario endpoint, Kafka producer |
| operations | Kotlin event consumer, deduplicated telemetry persistence, alert rules, incident history and RBAC |
| dashboard | React JS workload tables, CPU/memory trends, incidents, collector status |
| infra/monitoring | Prometheus scrape config and Grafana provisioned dashboard |
| infra/k8s, helm | ClusterIP services, resource requests, probes, namespace RBAC, optional HPA |
| infra/terraform | Azure AKS, ACR, role assignment, Log Analytics workspace and OMS agent config |
| scripts, load, .github | Smoke test, k6 thresholds, CI |

## API routes (localhost)
GET /api/summary, /api/workloads, /api/telemetry?uid=..., /api/incidents, /api/incidents/{id}/history, /agent/status (viewer or admin)
POST /api/incidents/{id}/ack and /agent/scenario/{normal|cpu-spike|pod-failure} (admin only; scenario changes rejected in Kubernetes mode).
Internal /actuator/health and /actuator/prometheus endpoints on both services.
```bash
curl -u viewer:viewer-demo http://localhost:8090/api/summary
curl -u admin:admin-demo -X POST http://localhost:8090/agent/scenario/cpu-spike
```
Windows: use curl.exe if curl is aliased.

## Documentation
- [Architecture and operational semantics](docs/ARCHITECTURE.md)
- [Azure deployment](docs/AZURE.md)
- [Testing and limitations](docs/VALIDATION.md)
- [Portfolio walkthrough](docs/PORTFOLIO.md)

## Scope and security
This is not a production SOC, multi-tenant platform, or Azure-certified deployment. Local demo uses HTTP Basic + BCrypt, fixed roles, credentials kept in dashboard memory and localhost-only ports. AKS access via port-forward only. No public ingress. Kubernetes service account can list/get pods and pod metrics in its own namespace, not mutate resources or access secrets. Azure Monitor is configured via Terraform; Azure resource health/node telemetry can be inspected separately in Azure Portal, not integrated into the custom UI. No actual Azure account was accessed.

Before production: TLS, Entra ID, workload identity, Key Vault, network policies, Kafka TLS/SASL and replication, managed PostgreSQL, data retention, HA/DR, alert hysteresis, email/notification policies, SLOs, security scanning and operational ownership. Local sample history grows until demo storage is reset; implement retention before continuous use.
