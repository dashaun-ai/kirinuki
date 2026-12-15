package ai.dashaun.kirinuki.account;

import java.io.IOException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

@Component
public class AccountAuthenticationFailureHandler implements AuthenticationFailureHandler {
    private final AuthThrottleService throttle;

    public AccountAuthenticationFailureHandler(AuthThrottleService throttle) { this.throttle = throttle; }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException, ServletException {
        throttle.failed("login", request.getParameter("username"), request.getRemoteAddr());
        response.sendRedirect(request.getContextPath() + "/login?error");
    }
}
