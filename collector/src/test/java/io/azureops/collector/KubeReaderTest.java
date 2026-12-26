package io.azureops.collector;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class KubeReaderTest {
 @Test void units(){assertEquals(125d,Quantities.cpuMillis("125m"));assertEquals(125d,Quantities.cpuMillis("125000000n"));assertEquals(1000d,Quantities.cpuMillis("1"));assertEquals(256d,Quantities.memoryMiB("256Mi"));assertEquals(1d,Quantities.memoryMiB("1024Ki"));}
}
