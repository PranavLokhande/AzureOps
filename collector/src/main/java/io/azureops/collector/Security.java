package io.azureops.collector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
@Configuration
class Security {
 @Bean InMemoryUserDetailsManager users(@Value("${azureops.admin-password}") String admin,@Value("${azureops.viewer-password}") String viewer){
  var enc=new BCryptPasswordEncoder();
  return new InMemoryUserDetailsManager(User.withUsername("admin").password(enc.encode(admin)).roles("ADMIN","VIEWER").build(),User.withUsername("viewer").password(enc.encode(viewer)).roles("VIEWER").build());
 }
 @Bean SecurityFilterChain chain(HttpSecurity http) throws Exception{
  return http.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
   .authorizeHttpRequests(a->a.requestMatchers("/actuator/health/**").permitAll().requestMatchers(HttpMethod.POST,"/agent/**").hasRole("ADMIN").requestMatchers("/agent/**","/actuator/prometheus").hasRole("VIEWER").anyRequest().denyAll()).httpBasic(b->{}).build();
 }
}
