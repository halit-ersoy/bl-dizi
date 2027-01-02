package com.ses.bldizi.config;

import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.AccountAccessLogService;
import com.ses.bldizi.util.ClientAccessHelper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AccountActivityFilter extends OncePerRequestFilter {

    private static final long COOKIE_CACHE_TTL_MS = 10L * 60L * 1000L;
    private static final int MAX_COOKIE_CACHE = 10_000;

    private record CachedUser(UUID userId, long expiresAt) {
    }

    private final PersonRepository personRepository;
    private final AccountAccessLogService accountAccessLogService;
    private final ConcurrentHashMap<String, CachedUser> cookieUserCache = new ConcurrentHashMap<>();

    @Autowired
    public AccountActivityFilter(PersonRepository personRepository,
                                 AccountAccessLogService accountAccessLogService) {
        this.personRepository = personRepository;
        this.accountAccessLogService = accountAccessLogService;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return ClientAccessHelper.isIgnoredActivityPath(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String authCookie = ClientAccessHelper.readCookie(request, "wdiAuth");
            if (authCookie != null && !authCookie.isEmpty()) {
                UUID userId = resolveUserId(authCookie);
                if (userId != null) {
                    accountAccessLogService.recordActivity(request, userId);
                }
            }
        } catch (Exception ignored) {
        }
        filterChain.doFilter(request, response);
    }

    private UUID resolveUserId(String authCookie) {
        String key = ClientAccessHelper.sha256(authCookie);
        long now = System.currentTimeMillis();
        CachedUser cached = cookieUserCache.get(key);
        if (cached != null && cached.expiresAt() > now) {
            return cached.userId();
        }
        if (cookieUserCache.size() > MAX_COOKIE_CACHE) {
            cookieUserCache.entrySet().removeIf(e -> e.getValue().expiresAt() <= now);
            if (cookieUserCache.size() > MAX_COOKIE_CACHE) {
                cookieUserCache.clear();
            }
        }
        UUID userId = personRepository.findUserIdByCookie(authCookie);
        if (userId != null) {
            cookieUserCache.put(key, new CachedUser(userId, now + COOKIE_CACHE_TTL_MS));
        }
        return userId;
    }
}
