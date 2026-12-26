package io.azureops.collector;
import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.*;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
final class KubeReader {
 private final HttpClient client;
 private final ObjectMapper json;
 private final String namespace;
 private static final Path SA=Path.of("/var/run/secrets/kubernetes.io/serviceaccount");
 KubeReader(ObjectMapper json,String namespace)throws Exception{
  if(!namespace.matches("[a-z0-9]([-a-z0-9]*[a-z0-9])?"))throw new IllegalArgumentException("Invalid namespace");
  this.json=json;this.namespace=namespace;
  var store=KeyStore.getInstance(KeyStore.getDefaultType());store.load(null,null);
  try(var in=Files.newInputStream(SA.resolve("ca.crt"))){store.setCertificateEntry("kube",CertificateFactory.getInstance("X.509").generateCertificate(in));}
  var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(store);
  var ssl=SSLContext.getInstance("TLS");ssl.init(null,tm.getTrustManagers(),null);
  client=HttpClient.newBuilder().sslContext(ssl).connectTimeout(Duration.ofSeconds(5)).build();
 }
 private JsonNode get(String path)throws Exception{
  var req=HttpRequest.newBuilder(URI.create("https://kubernetes.default.svc"+path)).timeout(Duration.ofSeconds(10))
   .header("Authorization","Bearer "+Files.readString(SA.resolve("token")).trim()).GET().build();
  var res=client.send(req,HttpResponse.BodyHandlers.ofString());
  if(res.statusCode()!=200)throw new IllegalStateException("Kubernetes API status "+res.statusCode());
  return json.readTree(res.body());
 }
 List<Telemetry> read()throws Exception{
  var pods=get("/api/v1/namespaces/"+namespace+"/pods");var metrics=new HashMap<String,double[]>();
  try{
   for(var p:get("/apis/metrics.k8s.io/v1beta1/namespaces/"+namespace+"/pods").path("items")){
    double cpu=0,mem=0;boolean valid=true;
    for(var c:p.path("containers")){try{cpu+=Quantities.cpuMillis(c.path("usage").path("cpu").asText());mem+=Quantities.memoryMiB(c.path("usage").path("memory").asText());}catch(RuntimeException e){valid=false;}}
    if(valid)metrics.put(p.path("metadata").path("name").asText(),new double[]{cpu,mem});
   }
  }catch(Exception e){System.err.println("Metrics API unavailable: CPU/memory omitted");}
  var result=new ArrayList<Telemetry>();
  for(var p:pods.path("items")){
   if(!p.path("metadata").path("deletionTimestamp").isMissingNode())continue;
   var name=p.path("metadata").path("name").asText();var status=p.path("status");
   var phase=status.path("phase").asText("Unknown");
   if(phase.equals("Succeeded"))continue;
   boolean ready=false;int restarts=0;
   for(var c:status.path("conditions"))if(c.path("type").asText().equals("Ready"))ready=c.path("status").asText().equals("True");
   for(var c:status.path("containerStatuses"))restarts+=c.path("restartCount").asInt();
   var m=metrics.get(name);
   result.add(new Telemetry(UUID.randomUUID(),"kubernetes",namespace,name,p.path("metadata").path("uid").asText(),Instant.now(),m==null?null:m[0],m==null?null:m[1],ready,restarts,phase));
  }return result;
 }
}
