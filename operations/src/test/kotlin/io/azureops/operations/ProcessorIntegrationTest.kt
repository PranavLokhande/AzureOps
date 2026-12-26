package io.azureops.operations
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.DynamicPropertyRegistry
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.util.UUID
@Testcontainers(disabledWithoutDocker=true)
@SpringBootTest(properties=["spring.kafka.listener.auto-startup=false","spring.kafka.admin.auto-create=false"])
class ProcessorIntegrationTest {
    companion object {
        @Container @JvmField val postgres=PostgreSQLContainer<Nothing>("postgres:16-alpine")
        @DynamicPropertySource @JvmStatic fun properties(r:DynamicPropertyRegistry){
            r.add("spring.datasource.url",postgres::getJdbcUrl)
            r.add("spring.datasource.username",postgres::getUsername)
            r.add("spring.datasource.password",postgres::getPassword)
        }
    }
    @Autowired lateinit var processor:Processor
    @Autowired lateinit var db:JdbcTemplate
    @Test fun replayAndRecovery(){
        val uid="test:"+UUID.randomUUID()
        val event=Telemetry(UUID.randomUUID(),"simulation","test","api",uid,Instant.now(),950.0,100.0,true,0,"Running")
        assertTrue(processor.accept(event))
        assertFalse(processor.accept(event))
        val id=db.queryForObject("select id from incidents where uid=?",UUID::class.java,uid)!!
        processor.acknowledge(id,"admin")
        assertEquals("ACKNOWLEDGED",db.queryForObject("select status from incidents where id=?",String::class.java,id))
        processor.accept(event.copy(eventId=UUID.randomUUID(),observedAt=event.observedAt.plusSeconds(1),cpuMillis=100.0))
        assertEquals("RESOLVED",db.queryForObject("select status from incidents where id=?",String::class.java,id))
        processor.accept(event.copy(eventId=UUID.randomUUID(),observedAt=event.observedAt.minusSeconds(1)))
        assertEquals(1,db.queryForObject("select count(*) from incidents where uid=?",Int::class.javaObjectType,uid))
    }
}
