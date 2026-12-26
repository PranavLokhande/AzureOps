# Deploy on Azure AKS (sandbox)
This deployment creates chargeable AKS node VMs, disks, ACR, Azure Monitor / Log Analytics ingestion and networking. Check region quota, subscription permissions and cost estimates, and create budget alerts before apply. No cloud resources were created or validated during project generation. Do not expose this application publicly.

Requirements: Azure CLI, Docker, Terraform >=1.6, Helm 3, kubectl, Bash/WSL. Use a dedicated demo subscription/resource group.
```bash
az login
cd infra/terraform
cp terraform.tfvars.example terraform.tfvars
# Edit subscription_id, globally unique acr_name and region.
terraform init
terraform validate
terraform plan -out demo.plan
terraform apply demo.plan
RG=$(terraform output -raw resource_group)
AKS=$(terraform output -raw cluster_name)
ACR=$(terraform output -raw registry_name)
REGISTRY=$(terraform output -raw registry)
az aks get-credentials --resource-group "$RG" --name "$AKS"
az acr login --name "$ACR"
cd ../..
docker build --build-arg SERVICE=collector -t "$REGISTRY/collector:1.0.0" .
docker build --build-arg SERVICE=operations -t "$REGISTRY/operations:1.0.0" .
docker build -t "$REGISTRY/dashboard:1.0.0" dashboard
docker push "$REGISTRY/collector:1.0.0"
docker push "$REGISTRY/operations:1.0.0"
docker push "$REGISTRY/dashboard:1.0.0"
```
Check kubectl context and use Linux/amd64 images for default node SKU. Role assignment propagation may take several minutes. Terraform enables Log Analytics via AKS oms_agent; verify Container Insights data in Azure Portal separately (not linked to UI). The workspace may incur ingestion and retention costs.

Create namespace and secrets (Bash/WSL):
```bash
kubectl create namespace azureops
DB_PASSWORD=$(openssl rand -hex 24)
ADMIN_PASSWORD=$(openssl rand -hex 24)
VIEWER_PASSWORD=$(openssl rand -hex 24)
kubectl -n azureops create secret generic azureops-secrets \
 --from-literal=DB_PASSWORD="$DB_PASSWORD" \
 --from-literal=ADMIN_PASSWORD="$ADMIN_PASSWORD" \
 --from-literal=VIEWER_PASSWORD="$VIEWER_PASSWORD"
# Store admin/viewer passwords securely.
```
Choose ONE deployment method:
```bash
helm upgrade --install azureops infra/helm/azureops -n azureops --set registry="$REGISTRY" --set-string tag=1.0.0
# OR raw manifest (must use azureops namespace):
sed "s|AZUREOPS_REGISTRY|$REGISTRY|g" infra/k8s/stack.yaml | kubectl -n azureops apply -f -
kubectl -n azureops get pods,svc,pvc
kubectl -n azureops rollout status deployment/collector --timeout=10m
kubectl -n azureops rollout status deployment/operations --timeout=10m
kubectl -n azureops rollout status deployment/dashboard --timeout=10m
kubectl -n azureops port-forward svc/dashboard 8090:80
```
Open http://localhost:8090 with generated credentials. Collector mode should show kubernetes and report pods in azureops namespace. It uses mounted service account CA and bearer token to call Kubernetes API. The Role permits get/list pod metadata/status and pod Metrics API only. No cluster-wide permissions.
```bash
kubectl -n azureops auth can-i list pods --as=system:serviceaccount:azureops:azureops-collector
kubectl -n azureops auth can-i delete pods --as=system:serviceaccount:azureops:azureops-collector
kubectl top pods -n azureops
kubectl -n azureops logs deployment/collector
```
Expected permissions: yes for list, no for delete. If Metrics API is unavailable, CPU/memory fields are null and readiness still appears. Check Metrics Server / cluster provider. Do not run simulation smoke test against live mode.

Optional read-only HPA for operations deployment (requires metrics API):
```bash
kubectl -n azureops apply -f infra/k8s/hpa.yaml
kubectl -n azureops get hpa
```
For a safe live observation test, create a disposable workload in the namespace via kubectl, not the dashboard. It will become visible at next poll. Remove it when finished; stale entries remain in historical data. Check Container Insights in Portal for node/cluster data. Prometheus and Grafana Compose monitoring is local only; for AKS use internal Actuator endpoints via port-forward or deploy a managed Prometheus configuration separately.

Cleanup (destructive demo only):
```bash
kubectl delete namespace azureops
cd infra/terraform
terraform plan -destroy
terraform destroy
```
Verify resource group and disks/registry/workspace are gone and check Azure cost management. Do not destroy another project's Terraform state.
