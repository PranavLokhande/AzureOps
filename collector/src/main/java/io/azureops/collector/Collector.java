package io.azureops.collector;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.*;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
@Component
class Collector {
 private final ObjectMapper json;private final KafkaTemplate<String,String> kafka;private final String mode,namespace;private final MeterRegistry meter;
 private volatile String scenario="normal"; private volatile String lastSuccess="never"; private volatile String lastError="";
 Collector(ObjectMapper json,KafkaTemplate<String,String> kafka,MeterRegistry meter,@Value("${azureops.mode}")String mode,@Value("${azureops.namespace}")String namespace){
  this.json=json;this.kafka=kafka;this.meter=meter;this.mode=mode;this.namespace=namespace;
  if(!Set.of("simulation","kubernetes").contains(mode))throw new IllegalArgumentException("Unknown collector mode");
 }
 @Scheduled(fixedDelayString="${azureops.interval-ms}")
 public void poll(){
  try{
   var events=mode.equals("simulation")?simulate():new KubeReader(json,namespace).read();
   for(var event:events){
    kafka.send("azureops.telemetry",event.uid(),json.writeValueAsString(event)).get(16,TimeUnit.SECONDS);
    meter.counter("azureops.collector.samples").increment();
   }
   lastSuccess=Instant.now().toString();lastError="";
  }catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();lastError=e.getClass().getSimpleName();meter.counter("azureops.collector.errors").increment();}
 }
 List<Telemetry> simulate(){
  var rows=new ArrayList<Telemetry>();var scene=scenario;
  for(var name:List.of("orders-api","inventory-worker","payments-api","notifications","gateway")){
   var r=ThreadLocalRandom.current();boolean spike=scene.equals("cpu-spike")&&name.equals("orders-api");
   boolean failed=scene.equals("pod-failure")&&name.equals("payments-api");
   rows.add(new Telemetry(UUID.randomUUID(),"simulation","demo",name,"demo:"+name,Instant.now(),spike?950d:r.nextDouble(38,240),r.nextDouble(90,320),!failed,failed?4:0,failed?"Running":"Running"));
  }return rows;
 }
 void scenario(String value){if(!mode.equals("simulation"))throw new ResponseStatusException(HttpStatus.CONFLICT,"Only simulation mode supports scenario changes");if(!Set.of("normal","cpu-spike","pod-failure").contains(value))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown scenario");scenario=value;}
 Map<String,String> status(){return Map.of("mode",mode,"scenario",scenario,"lastSuccess",lastSuccess,"lastError",lastError);}
}
@Configuration
class Topics {
 @Bean NewTopic telemetryTopic(){return TopicBuilder.name("azureops.telemetry").partitions(3).replicas(1).build();}
 @Bean NewTopic telemetryDlt(){return TopicBuilder.name("azureops.telemetry.DLT").partitions(3).replicas(1).build();}
}
@RestController @RequestMapping("/agent")
class AgentApi {
 private final Collector collector;AgentApi(Collector c){collector=c;}
 @GetMapping("/status") Object status(){return collector.status();}
 @PostMapping("/scenario/{value}") Object scenario(@PathVariable String value){collector.scenario(value);return collector.status();}
}
