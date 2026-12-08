package com.example.marketplace_backend.config;

import java.util.List;
import com.example.marketplace_backend.auth.PlatformUser;
import com.example.marketplace_backend.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.*;
import org.springframework.security.web.context.*;
import org.springframework.security.web.csrf.*;

@Configuration
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean UserDetailsService userDetailsService(UserRepository users) {
        return username -> users.findByUsernameIgnoreCase(username).map(PlatformUser::new)
                .orElseThrow(() -> new UsernameNotFoundException("账号不可用"));
    }

    @Bean AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder passwords) {
        var provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(passwords);
        return new ProviderManager(provider);
    }

    @Bean SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean CsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrf) {
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrf)));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UserRepository users, SecurityJson json,
                                            SecurityContextRepository contexts, CsrfTokenRepository csrf,
                                            @Value("${app.rate-limit.enabled:true}") boolean rateLimitEnabled,
                                            @Value("${app.ai.rate-limit.per-minute:10}") int aiPerMinute) throws Exception {
        var sessionFilter = new SessionValidityFilter(users, json);
        var rateLimitFilter = new RateLimitFilter(rateLimitEnabled, json, aiPerMinute);
        http.securityContext(context -> context.securityContextRepository(contexts))
                .csrf(config -> config.csrfTokenRepository(csrf))
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/categories", "/api/products", "/api/products/{id:[0-9]+}", "/api/files/{id:[0-9]+}").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) -> json.write(response, 401, "请先登录"))
                        .accessDeniedHandler((request, response, ex) -> json.write(response, 403,
                                ex instanceof CsrfException ? "安全令牌失效，请刷新后重试" : "无权执行此操作")))
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, auth) -> json.success(response)))
                .addFilterAfter(sessionFilter, SecurityContextHolderFilter.class)
                .addFilterAfter(rateLimitFilter, SessionValidityFilter.class);
        return http.build();
    }
}
