package io.azureops.operations
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.time.Instant
import java.util.UUID
class RulesTest {
    private fun event(cpu:Double?,ready:Boolean=true,memory:Double?=128.0)=Telemetry(UUID.randomUUID(),"simulation","demo","api","demo:api",Instant.now(),cpu,memory,ready,0,"Running")
    @Test fun normal(){assertNull(Rules.evaluate(event(100.0),800.0,768.0))}
    @Test fun highCpu(){assertEquals("HIGH_CPU",Rules.evaluate(event(950.0),800.0,768.0)?.reason)}
    @Test fun notReadyWins(){assertEquals("POD_NOT_READY",Rules.evaluate(event(950.0,false),800.0,768.0)?.reason)}
    @Test fun missingMetrics(){assertNull(Rules.evaluate(event(null,true,null),800.0,768.0))}
}
