package io.azureops.operations
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.*
import org.springframework.stereotype.Service
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.util.backoff.FixedBackOff
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.provisioning.InMemoryUserDetailsManager
import org.springframework.security.core.userdetails.User
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import io.micrometer.core.instrument.MeterRegistry
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@SpringBootApplication
class OperationsApplication
fun main(args:Array<String>){runApplication<OperationsApplication>(*args)}
data class Telemetry(val eventId:UUID,val source:String,val namespace:String,val workload:String,val uid:String,val observedAt:Instant,
                     val cpuMillis:Double?,val memoryMiB:Double?,val ready:Boolean,val restarts:Int,val phase:String)
data class Alert(val reason:String,val severity:String)
object Rules {
    fun evaluate(event:Telemetry,cpu:Double,memory:Double):Alert? = when {
        !event.ready -> Alert("POD_NOT_READY","CRITICAL")
        event.cpuMillis != null && event.cpuMillis >= cpu -> Alert("HIGH_CPU","WARNING")
        event.memoryMiB != null && event.memoryMiB >= memory -> Alert("HIGH_MEMORY","WARNING")
        else -> null
    }
}
@Configuration
class Config {
    @Bean fun handler(kafka:KafkaTemplate<String,String>):DefaultErrorHandler{
        val recoverer=DeadLetterPublishingRecoverer(kafka){record,_->if(record.topic().endsWith(".DLT"))throw IllegalStateException("DLT audit unavailable") else TopicPartition(record.topic()+".DLT",record.partition())}
        recoverer.setFailIfSendResultIsError(true)
        return DefaultErrorHandler(recoverer,FixedBackOff(2000L,3L))
    }
    @Bean fun users(@Value("\${azureops.admin-password}") admin:String,@Value("\${azureops.viewer-password}") viewer:String):InMemoryUserDetailsManager{
        val enc=BCryptPasswordEncoder()
        return InMemoryUserDetailsManager(User.withUsername("admin").password(enc.encode(admin)).roles("ADMIN","VIEWER").build(),User.withUsername("viewer").password(enc.encode(viewer)).roles("VIEWER").build())
    }
    @Bean fun chain(http:HttpSecurity):SecurityFilterChain = http.csrf{it.disable()}.sessionManagement{it.sessionCreationPolicy(SessionCreationPolicy.STATELESS)}
        .authorizeHttpRequests{it.requestMatchers("/actuator/health/**").permitAll().requestMatchers(HttpMethod.POST,"/api/**").hasRole("ADMIN").requestMatchers("/api/**","/actuator/prometheus").hasRole("VIEWER").anyRequest().denyAll()}.httpBasic{}.build()
}
@Service
class Processor(private val db:JdbcTemplate, @Value("\${azureops.cpu-threshold}") private val cpu:Double,@Value("\${azureops.memory-threshold}") private val memory:Double){
    @Transactional
    fun accept(e:Telemetry):Boolean {
        require(e.uid.isNotBlank() && e.uid.length<=500 && e.source in setOf("simulation","kubernetes") && e.restarts>=0)
        require(e.cpuMillis==null || (e.cpuMillis.isFinite() && e.cpuMillis>=0))
        require(e.memoryMiB==null || (e.memoryMiB.isFinite() && e.memoryMiB>=0))
        val ts=e.observedAt.atOffset(ZoneOffset.UTC)
        val inserted=db.update("insert into telemetry(event_id,source,namespace,workload,uid,observed_at,cpu_millis,memory_mib,ready,restarts,phase) values(?,?,?,?,?,?,?,?,?,?,?) on conflict(event_id) do nothing",e.eventId,e.source,e.namespace,e.workload,e.uid,ts,e.cpuMillis,e.memoryMiB,e.ready,e.restarts,e.phase)
        if(inserted==0)return false
        val latest=db.update("""insert into workload_latest(uid,source,namespace,workload,observed_at,cpu_millis,memory_mib,ready,restarts,phase) values(?,?,?,?,?,?,?,?,?,?)
            on conflict(uid) do update set source=excluded.source,namespace=excluded.namespace,workload=excluded.workload,observed_at=excluded.observed_at,cpu_millis=excluded.cpu_millis,memory_mib=excluded.memory_mib,ready=excluded.ready,restarts=excluded.restarts,phase=excluded.phase
            where workload_latest.observed_at < excluded.observed_at""",e.uid,e.source,e.namespace,e.workload,ts,e.cpuMillis,e.memoryMiB,e.ready,e.restarts,e.phase)
        if(latest==0)return true
        // The latest row upsert serializes active incident changes for this UID.
        val active=db.queryForList("select id,reason,severity,status from incidents where uid=? and status in ('OPEN','ACKNOWLEDGED') for update",e.uid).firstOrNull()
        val alert=Rules.evaluate(e,cpu,memory)
        if(alert==null){
            // Missing live metrics cannot prove resource recovery.
            if(active!=null && ((active["reason"]=="HIGH_CPU" && e.cpuMillis==null)||(active["reason"]=="HIGH_MEMORY" && e.memoryMiB==null)))return true
            if(active!=null){
                db.update("update incidents set status='RESOLVED',resolved_at=?,updated_at=? where id=?",ts,ts,active["id"])
                history(active["id"] as UUID,"AUTO_RESOLVED","rules")
            }
        }else if(active==null){
            val id=UUID.randomUUID()
            db.update("insert into incidents(id,uid,reason,severity,status,opened_at,updated_at) values(?,?,?,?,'OPEN',?,?)",id,e.uid,alert.reason,alert.severity,ts,ts)
            history(id,"OPENED","rules")
        }else if(active["reason"]!=alert.reason){
            db.update("update incidents set reason=?,severity=?,status='OPEN',acknowledged_by=null,updated_at=? where id=?",alert.reason,alert.severity,ts,active["id"])
            history(active["id"] as UUID,"RULE_CHANGED:"+alert.reason,"rules")
        }else{
            db.update("update incidents set updated_at=? where id=?",ts,active["id"])
        }
        return true
    }
    @Transactional
    fun acknowledge(id:UUID,actor:String){
        val n=db.update("update incidents set status='ACKNOWLEDGED',acknowledged_by=?,updated_at=now() where id=? and status='OPEN'",actor,id)
        if(n==0)throw ResponseStatusException(HttpStatus.CONFLICT,"Incident is not open")
        history(id,"ACKNOWLEDGED",actor)
    }
    private fun history(id:UUID,action:String,actor:String){db.update("insert into incident_history(incident_id,action,actor) values(?,?,?)",id,action,actor)}
}
@Component
class Consumer(private val processor:Processor,private val json:ObjectMapper,private val meter:MeterRegistry,private val db:JdbcTemplate){
    @KafkaListener(topics=["azureops.telemetry"])
    fun consume(raw:String){
        if(processor.accept(json.readValue(raw,Telemetry::class.java)))meter.counter("azureops.telemetry.accepted").increment()
        else meter.counter("azureops.telemetry.duplicates").increment()
    }
    @KafkaListener(topics=["azureops.telemetry.DLT"],groupId="azureops-dlt-v1")
    fun deadLetter(record:ConsumerRecord<String,String>){
        db.update("insert into dead_letters(record_id) values(?) on conflict do nothing","${record.topic()}:${record.partition()}:${record.offset()}")
        meter.counter("azureops.telemetry.deadletters").increment()
    }
}
@RestController @RequestMapping("/api")
class OperationsApi(private val db:JdbcTemplate,private val processor:Processor){
    @GetMapping("/summary") fun summary():Map<String,Any> = db.queryForMap("""select
        (select count(*) from workload_latest where observed_at>now()-interval '60 seconds') fresh_workloads,
        (select count(*) from workload_latest where observed_at>now()-interval '60 seconds' and ready) ready_workloads,
        (select count(*) from workload_latest where observed_at<=now()-interval '60 seconds') stale_workloads,
        (select count(*) from incidents where status in ('OPEN','ACKNOWLEDGED')) active_incidents,
        (select count(*) from telemetry) samples,(select count(*) from dead_letters) dead_letters""")
    @GetMapping("/workloads") fun workloads()=db.queryForList("select *, observed_at<=now()-interval '60 seconds' as stale from workload_latest order by observed_at desc limit 200")
    @GetMapping("/telemetry") fun telemetry(@RequestParam uid:String)=db.queryForList("select observed_at,cpu_millis,memory_mib,ready from telemetry where uid=? order by observed_at desc limit 60",uid)
    @GetMapping("/incidents") fun incidents()=db.queryForList("select i.*,w.workload,w.namespace,w.source from incidents i join workload_latest w on w.uid=i.uid order by i.updated_at desc limit 200")
    @GetMapping("/incidents/{id}/history") fun history(@PathVariable id:UUID)=db.queryForList("select action,actor,happened_at from incident_history where incident_id=? order by id",id)
    @PostMapping("/incidents/{id}/ack") fun ack(@PathVariable id:UUID,principal:java.security.Principal):Map<String,String>{processor.acknowledge(id,principal.name);return mapOf("status" to "ACKNOWLEDGED")}
}
