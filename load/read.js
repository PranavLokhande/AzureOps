import http from 'k6/http';
import encoding from 'k6/encoding';
import {check,sleep} from 'k6';
export const options={vus:10,duration:'30s',thresholds:{http_req_failed:['rate<0.01'],http_req_duration:['p(95)<500']}};
const base=__ENV.BASE_URL||'http://localhost:8090';
const headers={Authorization:'Basic '+encoding.b64encode('viewer:'+(__ENV.VIEWER_PASSWORD||'viewer-demo'))};
export default function(){
 const results=http.batch(['/api/summary','/api/workloads','/api/incidents'].map(p=>['GET',base+p,null,{headers}]));
 results.forEach(r=>check(r,{'read status 200':x=>x.status===200}));
 sleep(1);
}
