package com.ses.bldizi.util;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

public final class ClientAccessHelper {

    public static final String DEVICE_COOKIE_NAME = "wdiDid";
    private static final int DEVICE_COOKIE_MAX_AGE_SECONDS = 365 * 24 * 60 * 60;

    private ClientAccessHelper() {
    }

    public static String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String ip = firstNonBlank(
                request.getHeader("CF-Connecting-IP"),
                firstCsvEntry(request.getHeader("X-Forwarded-For")),
                request.getHeader("X-Real-IP"),
                request.getRemoteAddr());
        return normalizeIp(ip);
    }

    public static String normalizeIp(String rawIp) {
        if (rawIp == null) {
            return null;
        }
        String ip = rawIp.trim();
        if (ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            return null;
        }
        int zoneIdx = ip.indexOf('%');
        if (zoneIdx > 0) {
            ip = ip.substring(0, zoneIdx);
        }
        if (ip.indexOf('.') > 0 && ip.indexOf(':') > 0 && ip.indexOf(':') == ip.lastIndexOf(':')) {
            ip = ip.substring(0, ip.indexOf(':'));
        }
        if (ip.startsWith("::ffff:")) {
            ip = ip.substring(7);
        }
        if (ip.length() > 64) {
            ip = ip.substring(0, 64);
        }
        return ip.toLowerCase();
    }

    public static boolean isTrackableIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        String normalized = ip.trim().toLowerCase();
        return !normalized.equals("unknown")
                && !normalized.equals("127.0.0.1")
                && !normalized.equals("::1")
                && !normalized.equals("0:0:0:0:0:0:0:1")
                && !normalized.equals("0.0.0.0");
    }

    public static String readCookie(HttpServletRequest request, String name) {
        if (request == null || name == null || request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (name.equalsIgnoreCase(cookie.getName()) && cookie.getValue() != null) {
                String value = cookie.getValue().trim();
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return null;
    }

    public static String readDeviceToken(HttpServletRequest request) {
        String token = readCookie(request, DEVICE_COOKIE_NAME);
        if (token == null || token.length() > 64) {
            return "";
        }
        return token;
    }

    public static String getOrCreateDeviceToken(HttpServletRequest request, HttpServletResponse response) {
        String existing = readDeviceToken(request);
        if (!existing.isEmpty()) {
            return existing;
        }
        String created = UUID.randomUUID().toString();
        if (response != null) {
            boolean isSecure = request != null && (request.isSecure()
                    || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto")));
            ResponseCookie cookie = ResponseCookie.from(DEVICE_COOKIE_NAME, created)
                    .path("/")
                    .httpOnly(true)
                    .secure(isSecure)
                    .sameSite("Lax")
                    .maxAge(DEVICE_COOKIE_MAX_AGE_SECONDS)
                    .build();
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return created;
    }

    public static String hashUserAgent(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "";
        }
        return sha256(userAgent.trim().toLowerCase());
    }

    public static String sha256(String value) {
        if (value == null) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(value.hashCode());
        }
    }

    public static String summarizeUserAgent(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Bilinmiyor";
        }
        String ua = userAgent.toLowerCase();
        String browser = "Tarayıcı";
        if (ua.contains("edg/")) browser = "Edge";
        else if (ua.contains("opr/") || ua.contains("opera")) browser = "Opera";
        else if (ua.contains("firefox/")) browser = "Firefox";
        else if (ua.contains("chrome/") || ua.contains("crios/")) browser = "Chrome";
        else if (ua.contains("safari/")) browser = "Safari";

        String os = "Bilinmeyen OS";
        if (ua.contains("iphone")) os = "iPhone";
        else if (ua.contains("ipad")) os = "iPad";
        else if (ua.contains("android")) os = "Android";
        else if (ua.contains("windows")) os = "Windows";
        else if (ua.contains("mac os x") || ua.contains("macintosh")) os = "macOS";
        else if (ua.contains("linux")) os = "Linux";

        String summary = browser + " / " + os;
        return summary.length() > 120 ? summary.substring(0, 120) : summary;
    }

    public static boolean isIgnoredActivityPath(String path) {
        if (path == null || path.isEmpty()) {
            return true;
        }
        String p = path.toLowerCase();
        if (p.startsWith("/elements/")
                || p.startsWith("/media/")
                || p.startsWith("/stream/")
                || p.startsWith("/videos/")
                || p.startsWith("/ws/")
                || p.startsWith("/webjars/")
                || p.startsWith("/error")
                || p.equals("/favicon.ico")
                || p.equals("/favicon.svg")
                || p.equals("/manifest.json")
                || p.equals("/robots.txt")
                || p.startsWith("/sitemap")
                || p.equals("/api/stats/active-users")) {
            return true;
        }
        return p.endsWith(".css") || p.endsWith(".js") || p.endsWith(".map")
                || p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg")
                || p.endsWith(".webp") || p.endsWith(".gif") || p.endsWith(".svg")
                || p.endsWith(".ico") || p.endsWith(".woff") || p.endsWith(".woff2")
                || p.endsWith(".ttf") || p.endsWith(".m3u8") || p.endsWith(".ts")
                || p.endsWith(".mp4") || p.endsWith(".vtt") || p.endsWith(".srt");
    }

    private static String firstCsvEntry(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String[] parts = header.split(",");
        for (String part : parts) {
            if (part != null && !part.trim().isEmpty() && !"unknown".equalsIgnoreCase(part.trim())) {
                return part.trim();
            }
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty() && !"unknown".equalsIgnoreCase(v.trim())) {
                return v.trim();
            }
        }
        return null;
    }
}
