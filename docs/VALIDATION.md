# Verification status
## Executed in authoring environment
- Parsed Maven POMs (XML), Spring configuration, Compose, Kubernetes, Helm (after placeholder substitution), CI, Prometheus and Grafana configuration (YAML/JSON).
- Compared raw manifest and substituted Helm resource objects; expected deployment and service inventory matched.
- Parsed Python smoke script and Node syntax-checked Vite config and k6 script.
- ZIP integrity checked at packaging.

## Not executed
- Java/Kotlin compilation, JUnit and Testcontainers: Java runtime present, but javac and Maven unavailable.
- Docker Compose integration and browser/React build: Docker and dependency cache unavailable.
- Helm lint, Terraform validation/plan, kubectl apply and real Azure deployment: relevant tools/account not available.
- k6 execution: no measured p95/RPS/availability/coverage.

CI is provided to verify the intended runtime behavior with dependencies and Docker. Passing static syntax checks does not guarantee compilation or integration correctness. Versions are pinned baselines, not audited or asserted latest.

## Expected behavior to verify
- Five fresh workloads in simulation.
- CPU scenario produces warning, pod failure critical.
- Viewer denied writes; admin acknowledges. Normal scenario resolves on a new sample.
- Repeated event ID creates no duplicate. Older event retained but doesn't overwrite current state.
- Missing Kubernetes metrics surfaced as unavailable.
- Load script target: p95 below 500ms and error rate under 1% at 10 VUs for 30 seconds. These are proposed thresholds, not actual measurements.
