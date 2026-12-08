package com.luciojr.payment.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Controle de acesso simples para uma API de demonstração/portfólio.
 *
 * <p>Em ambiente compartilhado, configure {@code PAYMENT_API_KEY} para
 * operações comuns e {@code PAYMENT_OPERATOR_KEY} para DLQ, reconciliação e
 * simulações. Sem chaves e sem a opção explícita de demonstração local, a API
 * falha fechada. Isto não substitui OAuth2/OIDC, mTLS ou gestão de chaves de
 * um provedor de pagamentos real.</p>
 */
@Component
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String ROLE_ATTRIBUTE = "payment.api.role";
    public static final String ROLE_CLIENT = "CLIENT";
    public static final String ROLE_OPERATOR = "OPERATOR";

    private final PaymentProperties properties;

    public ApiKeyAuthenticationFilter(PaymentProperties properties) {
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || path.equals("/") || path.equals("/index.html")
                || path.equals("/actuator/health") || path.startsWith("/actuator/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        PaymentProperties.Security security = properties.security();
        if (security != null && security.allowUnauthenticated()) {
            request.setAttribute(ROLE_ATTRIBUTE, ROLE_OPERATOR);
            filterChain.doFilter(request, response);
            return;
        }

        String presented = request.getHeader("X-API-Key");
        boolean operator = matches(presented, security == null ? null : security.operatorKey());
        boolean client = operator || matches(presented, security == null ? null : security.apiKey());

        if (!client) {
            boolean unconfigured = security == null
                    || (isBlank(security.apiKey()) && isBlank(security.operatorKey()));
            writeError(response,
                    unconfigured ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.UNAUTHORIZED,
                    unconfigured
                            ? "API sem chave configurada. Defina PAYMENT_API_KEY ou habilite apenas a demonstração local."
                            : "Cabeçalho X-API-Key ausente ou inválido.");
            return;
        }

        if (requiresOperator(request) && !operator) {
            writeError(response, HttpStatus.FORBIDDEN,
                    "Esta operação exige a chave de operador.");
            return;
        }

        request.setAttribute(ROLE_ATTRIBUTE, operator ? ROLE_OPERATOR : ROLE_CLIENT);
        filterChain.doFilter(request, response);
    }

    private boolean requiresOperator(HttpServletRequest request) {
        String path = request.getRequestURI();
        return (path.equals("/api/v1/payments") && "GET".equalsIgnoreCase(request.getMethod()))
                || path.startsWith("/api/v1/payments/dlq")
                || path.startsWith("/api/v1/payments/reconciliation")
                || path.startsWith("/api/v1/payments/simulate")
                || path.startsWith("/actuator")
                || path.startsWith("/swagger-ui")
                || path.startsWith("/api-docs");
    }

    private boolean matches(String presented, String configured) {
        if (isBlank(presented) || isBlank(configured)) {
            return false;
        }
        return MessageDigest.isEqual(
                presented.getBytes(StandardCharsets.UTF_8),
                configured.getBytes(StandardCharsets.UTF_8));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":" + status.value()
                + ",\"error\":\"" + status.getReasonPhrase()
                + "\",\"message\":\"" + message.replace("\"", "'") + "\"}");
    }
}
