package com.harf29.commerce.account;

import com.harf29.commerce.staff.StaffAuthenticationFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(AccountProperties.class)
public class AccountSecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain securityFilterChain(
        HttpSecurity http,
        SessionAuthenticationFilter sessionAuthentication,
        StaffAuthenticationFilter staffAuthentication,
        AccountCsrfFilter csrf
    ) throws Exception {
        http
            .csrf(config -> config.disable())
            .httpBasic(config -> config.disable())
            .formLogin(config -> config.disable())
            .logout(config -> config.disable())
            .sessionManagement(config ->
                config.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/**").permitAll()
                .requestMatchers("/api/v1/system/**").permitAll()
                .requestMatchers("/api/v1/catalog/**").permitAll()
                .requestMatchers("/api/v1/search/**").permitAll()
                .requestMatchers("/api/v1/pricing/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/cart/reorder/**").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/cart/**", "/api/v1/cart").permitAll()
                .requestMatchers("/api/v1/checkout/**", "/api/v1/checkout").hasRole("CUSTOMER")
                .requestMatchers("/api/v1/orders/**", "/api/v1/orders").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/v1/account/csrf").permitAll()
                .requestMatchers("/api/v1/admin/auth/login", "/api/v1/admin/auth/login/2fa").permitAll()
                .requestMatchers("/api/v1/admin/**").hasRole("STAFF")
                .requestMatchers(
                    "/api/v1/account/register",
                    "/api/v1/account/login",
                    "/api/v1/account/verify-email",
                    "/api/v1/account/verification/resend",
                    "/api/v1/account/password/reset/request",
                    "/api/v1/account/password/reset/confirm",
                    "/api/v1/account/email-change/confirm",
                    "/api/v1/account/email-change/cancel",
                    "/api/v1/account/email-change/undo"
                ).permitAll()
                .requestMatchers("/api/v1/account/**").hasRole("CUSTOMER")
                .anyRequest().permitAll()
            )
            .exceptionHandling(config ->
                config.authenticationEntryPoint((request, response, exception) ->
                    response.sendError(401)
                )
            )
            .addFilterBefore(csrf, AuthorizationFilter.class)
            .addFilterBefore(staffAuthentication, AnonymousAuthenticationFilter.class)
            .addFilterBefore(sessionAuthentication, AnonymousAuthenticationFilter.class);

        return http.build();
    }
}
