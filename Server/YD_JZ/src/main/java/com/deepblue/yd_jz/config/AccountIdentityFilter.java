package com.deepblue.yd_jz.config;

import com.deepblue.yd_jz.utils.AuthUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

/** Resolve identity before OSIV can obtain a JPA connection. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class AccountIdentityFilter extends OncePerRequestFilter {
    private final AuthUtils auth;
    public AccountIdentityFilter(AuthUtils auth) { this.auth = auth; }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        AccountContext.clear();
        try {
            String token = request.getHeader("Authorization");
            if (request.getMethod().equals("GET") && request.getRequestURI().startsWith("/image/"))
                token = token == null ? request.getParameter("token") : token;
            var identity = auth.findByToken(token);
            AccountContext.set(identity);
            chain.doFilter(request, response);
        } catch (IllegalStateException e) {
            response.setStatus(500);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":500,\"msg\":\"读取账户信息失败，请检查认证文件\"}");
        } finally { AccountContext.clear(); }
    }
}
