"""End-to-end scenario in simulation mode only."""
import base64,json,os,time,urllib.request,urllib.error
BASE=os.getenv("BASE_URL","http://localhost:8090")
def call(path,post=False,viewer=False):
    user="viewer" if viewer else "admin"
    p=os.getenv(user.upper()+"_PASSWORD",user+"-demo")
    req=urllib.request.Request(BASE+path,method="POST" if post else "GET",headers={"Authorization":"Basic "+base64.b64encode(f"{user}:{p}".encode()).decode()})
    with urllib.request.urlopen(req,timeout=10) as r:return json.load(r)
def await_result(fn,timeout=120):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        try:
            result=fn()
            if result:return result
        except (OSError,urllib.error.URLError):pass
        time.sleep(3)
    raise AssertionError("Timed out waiting for expected state")
await_result(lambda:call("/api/summary")["fresh_workloads"]>=5,300)
assert call("/agent/status")["mode"]=="simulation"
try:call("/agent/scenario/cpu-spike",True,True)
except urllib.error.HTTPError as e:assert e.code==403
else:raise AssertionError("Viewer can change scenarios")
try:
    call("/agent/scenario/cpu-spike",True)
    incident=await_result(lambda:next((i for i in call("/api/incidents") if i["reason"]=="HIGH_CPU" and i["status"]=="OPEN"),None))
    call(f"/api/incidents/{incident['id']}/ack",True)
    assert any(i["id"]==incident["id"] and i["status"]=="ACKNOWLEDGED" for i in call("/api/incidents"))
    call("/agent/scenario/normal",True)
    await_result(lambda:any(i["id"]==incident["id"] and i["status"]=="RESOLVED" for i in call("/api/incidents")))
    history=call(f"/api/incidents/{incident['id']}/history")
    assert {"OPENED","ACKNOWLEDGED","AUTO_RESOLVED"} <= {h["action"] for h in history}
    print("PASS: Kafka samples, viewer RBAC, CPU alert, acknowledgement, auto-recovery and audit.")
finally:call("/agent/scenario/normal",True)
