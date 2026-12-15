package ai.dashaun.kirinuki.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import ai.dashaun.kirinuki.account.AccountAuthenticationFailureHandler;
import ai.dashaun.kirinuki.account.AccountAuthenticationSuccessHandler;
import ai.dashaun.kirinuki.account.AccountSessionFilter;
import ai.dashaun.kirinuki.account.AuthThrottlingFilter;
import ai.dashaun.kirinuki.account.FederatedOAuth2UserService;
import ai.dashaun.kirinuki.account.FederatedOidcUserService;

@Configuration
public class SecurityConfig {
    private final boolean csrfEnabled;

    public SecurityConfig(@Value("${kirinuki.security.csrf-enabled:true}") boolean csrfEnabled) {
        this.csrfEnabled = csrfEnabled;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AccountAuthenticationSuccessHandler successHandler,
            AccountAuthenticationFailureHandler failureHandler, AuthThrottlingFilter throttlingFilter,
            AccountSessionFilter accountSessionFilter, FederatedOAuth2UserService oauth2UserService,
            FederatedOidcUserService oidcUserService,
            ObjectProvider<ClientRegistrationRepository> clientRegistrations) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/", "/login", "/signup", "/forgot-password",
                                "/reset-password", "/verify-email", "/mfa", "/invitations/accept", "/error", "/css/**",
                                "/js/**", "/images/**", "/favicon.ico", "/actuator/health", "/actuator/info")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/login", "/signup", "/forgot-password", "/reset-password",
                                "/mfa").permitAll()
                        .requestMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/ingest", "/videos/**").hasAnyRole("OWNER", "EDITOR")
                        .requestMatchers(HttpMethod.PUT, "/videos/**").hasAnyRole("OWNER", "EDITOR")
                        .requestMatchers(HttpMethod.PATCH, "/videos/**").hasAnyRole("OWNER", "EDITOR")
                        .requestMatchers(HttpMethod.DELETE, "/videos/**").hasAnyRole("OWNER", "EDITOR")
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .usernameParameter("username")
                        .successHandler(successHandler)
                        .failureHandler(failureHandler)
                        .permitAll())
                .httpBasic(Customizer.withDefaults())
                .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint("/login"), new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler((request, response, authentication) -> response.sendRedirect("/?logout"))
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .permitAll())
                .addFilterBefore(throttlingFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(accountSessionFilter, BasicAuthenticationFilter.class)
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.migrateSession()));
        if (clientRegistrations.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth.loginPage("/login").successHandler(successHandler)
                    .failureUrl("/login?error")
                    .userInfoEndpoint(userInfo -> userInfo.userService(oauth2UserService)
                            .oidcUserService(oidcUserService)));
        }
        if (csrfEnabled) http.csrf(csrf -> csrf.requireCsrfProtectionMatcher(csrfProtection()));
        else http.csrf(csrf -> csrf.disable());
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    private RequestMatcher csrfProtection() {
        RequestMatcher basicAuthentication = request -> {
            String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
            return authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, 6);
        };
        return new AndRequestMatcher(CsrfFilter.DEFAULT_CSRF_MATCHER, new NegatedRequestMatcher(basicAuthentication));
    }
}
