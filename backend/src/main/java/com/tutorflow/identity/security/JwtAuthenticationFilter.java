package com.tutorflow.identity.security;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Validates JWT Bearer tokens against server-side session, user, membership, and tenant state,
 * binds {@link TenantContextHolder}, and rejects forged cross-tenant headers/query parameters.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";
    private static final List<String> PUBLIC_AUTH_PATHS = List.of(
            "/api/v1/auth/register-centre",
            "/api/v1/auth/activate",
            "/api/v1/auth/activate/resend",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/password-reset/request",
            "/api/v1/auth/password-reset/confirm",
            "/api/v1/webhooks/whatsapp",
            "/api/v1/system/health"
    );

    private final JwtService jwtService;
    private final UserAuthorityResolver authorityResolver;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            UserAuthorityResolver authorityResolver,
            ObjectMapper objectMapper
    ) {
        this.jwtService = jwtService;
        this.authorityResolver = authorityResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PUBLIC_AUTH_PATHS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(authHeader) || !authHeader.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawToken = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (!StringUtils.hasText(rawToken)) {
            writeProblem(response, ErrorCode.UNAUTHORIZED, "Access token is missing.", request.getRequestURI());
            return;
        }

        try {
            JwtService.VerifiedAccessClaims claims = jwtService.parseAndValidate(rawToken);
            AuthenticatedPrincipal principal = authorityResolver.resolveAndValidateSession(
                    claims.sessionId(),
                    claims.userId(),
                    claims.tenantId()
            );

            // Reject any client attempt to spoof or override the server-resolved tenant via header/query param
            if (hasMismatchedTenantHint(request, principal)) {
                log.warn("Rejected cross-tenant hint attempt userId={} resolvedTenantId={} path={}",
                        principal.userId(), principal.tenantId(), request.getRequestURI());
                writeProblem(
                        response,
                        ErrorCode.FORBIDDEN,
                        "Cross-tenant access rejected: workspace is resolved strictly from your authenticated session.",
                        request.getRequestURI()
                );
                return;
            }

            List<GrantedAuthority> authorities = new ArrayList<>();
            for (String role : principal.roles()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
            }
            for (String perm : principal.permissions()) {
                authorities.add(new SimpleGrantedAuthority(perm));
            }

            String requestedMode = request.getHeader("X-Workspace-Mode");
            String activeMode = UserAuthorityResolver.resolveEffectiveMode(
                    principal.roles(),
                    principal.permissions(),
                    requestedMode
            );
            TenantContextHolder.set(new TenantContext(
                    principal.tenantId(),
                    principal.userId(),
                    activeMode,
                    principal.roles(),
                    principal.permissions()
            ));

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, authorities);
            SecurityContextHolder.getContext().setAuthentication(authentication);

            filterChain.doFilter(request, response);
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();
            TenantContextHolder.clear();
            writeProblem(response, ErrorCode.UNAUTHORIZED, "Access token is invalid or expired.", request.getRequestURI());
        } catch (ApiException ex) {
            SecurityContextHolder.clearContext();
            TenantContextHolder.clear();
            writeProblem(response, ex.errorCode(), ex.getMessage(), request.getRequestURI());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private boolean hasMismatchedTenantHint(HttpServletRequest request, AuthenticatedPrincipal principal) {
        String resolved = principal.tenantId().toString();
        String headerTenantId = request.getHeader("X-Tenant-Id");
        if (StringUtils.hasText(headerTenantId) && !headerTenantId.trim().equalsIgnoreCase(resolved)) {
            return true;
        }
        String queryTenantId = request.getParameter("tenantId");
        return StringUtils.hasText(queryTenantId) && !queryTenantId.trim().equalsIgnoreCase(resolved);
    }

    private void writeProblem(
            HttpServletResponse response,
            ErrorCode errorCode,
            String detail,
            String path
    ) throws IOException {
        ProblemDetail problem = GlobalExceptionHandler.buildProblem(errorCode, detail, path, null);
        response.setStatus(errorCode.httpStatus().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
