package io.azureops.collector;
import java.util.Map;
import java.math.BigDecimal;
public final class Quantities {
 public static double cpuMillis(String s){
  if(s.endsWith("n"))return Double.parseDouble(s.substring(0,s.length()-1))/1e6;
  if(s.endsWith("u"))return Double.parseDouble(s.substring(0,s.length()-1))/1000;
  if(s.endsWith("m"))return Double.parseDouble(s.substring(0,s.length()-1));
  return Double.parseDouble(s)*1000;
 }
 public static double memoryMiB(String s){
  var suffix=Map.of("Ki",1024d,"Mi",1048576d,"Gi",1073741824d,"Ti",1099511627776d,"K",1000d,"M",1e6,"G",1e9,"k",1000d);
  for(var e:suffix.entrySet())if(s.endsWith(e.getKey()))return Double.parseDouble(s.substring(0,s.length()-e.getKey().length()))*e.getValue()/1048576;
  return new BigDecimal(s).doubleValue()/1048576;
 }
}
