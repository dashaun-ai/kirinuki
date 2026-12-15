package ai.dashaun.kirinuki.account;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AuthThrottlingFilter extends OncePerRequestFilter {
    private static final Map<String, String> SCOPES = Map.of(
            "/login", "login", "/mfa", "mfa", "/forgot-password", "recovery", "/reset-password", "recovery",
            "/signup", "signup");
    private final AuthThrottleService throttle;

    public AuthThrottlingFilter(AuthThrottleService throttle) { this.throttle = throttle; }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.POST.matches(request.getMethod()) || !SCOPES.containsKey(path(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = path(request);
        String scope = SCOPES.get(path);
        String identity = request.getParameter("username") != null ? request.getParameter("username")
                : request.getParameter("email");
        Duration retry = throttle.check(scope, identity, request.getRemoteAddr());
        if (!retry.isZero()) {
            if ("/login".equals(path)) response.sendRedirect(request.getContextPath() + "/login?locked");
            else {
                response.setStatus(429);
                response.setContentType("text/plain;charset=UTF-8");
                response.getWriter().write("Too many attempts. Please try again later.");
            }
            return;
        }
        chain.doFilter(request, response);
        if ("/forgot-password".equals(path) || "/signup".equals(path)) {
            throttle.failed(scope, identity, request.getRemoteAddr());
        }
    }

    private String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }
}
