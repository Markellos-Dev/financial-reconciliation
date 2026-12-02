package dev.markellos.reconciliation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
  @Bean
  InMemoryUserDetailsManager users(
      @Value("${app.admin-password}") String admin,
      @Value("${app.member-password}") String member) {
    var encoder = new BCryptPasswordEncoder();
    return new InMemoryUserDetailsManager(
        User.withUsername("admin")
            .password("{bcrypt}" + encoder.encode(admin))
            .roles("ADMIN")
            .build(),
        User.withUsername("member")
            .password("{bcrypt}" + encoder.encode(member))
            .roles("MEMBER")
            .build());
  }

  @Bean
  SecurityFilterChain security(HttpSecurity http) throws Exception {
    return http.csrf(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            a ->
                a.requestMatchers("/actuator/health", "/openapi.yaml")
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/sessions")
                    .hasRole("ADMIN")
                    .requestMatchers("/api/imports/**", "/api/reconciliations/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated())
        .httpBasic(Customizer.withDefaults())
        .build();
  }
}
