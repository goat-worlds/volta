package ci.volta.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Limite par adresse IP des routes publiques qui déclenchent un envoi : le
 * dépôt d'une demande (10/min) et ses codes de vérification (30/min). Sans
 * elle, un robot pourrait faire partir des SMS payants en boucle.
 *
 * <p>L'IP du client : derrière Traefik puis le nginx de volta-web, la dernière
 * valeur de {@code X-Forwarded-For} est Traefik (ajoutée par nginx), l'avant-
 * dernière le client (ajoutée par Traefik). Les valeurs plus à gauche viennent
 * du client et ne comptent pas. Sans en-tête : l'adresse de la connexion.
 *
 * <p>En mémoire, par instance (un seul conteneur) : un redémarrage remet les
 * compteurs à zéro, les limites en base (par demande, par destinataire) restent.
 */
@Component
@Order(1)
public class PublicRateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000;
    private static final int CREATE_PER_MIN = 10;
    private static final int OTP_PER_MIN = 30;

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    private static String bucket(HttpServletRequest req) {
        String path = req.getRequestURI();
        if (path == null) return null;
        if ("POST".equals(req.getMethod()) && path.equals("/api/public/requests")) return "create";
        if (path.startsWith("/api/public/requests/") && path.contains("/otp")) return "otp";
        return null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return bucket(request) == null;
    }

    public static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] parts = xff.split(",");
            String ip = parts.length >= 2 ? parts[parts.length - 2] : parts[0];
            return ip.trim();
        }
        return req.getRemoteAddr();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String b = bucket(request);
        int max = "create".equals(b) ? CREATE_PER_MIN : OTP_PER_MIN;
        long now = System.currentTimeMillis();
        Deque<Long> window = hits.computeIfAbsent(b + "|" + clientIp(request), k -> new ConcurrentLinkedDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() > WINDOW_MS) window.pollFirst();
            if (window.size() >= max) {
                response.setStatus(429);
                response.setHeader("Retry-After", "60");
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"status\":429,\"message\":\"Trop de tentatives, réessayez dans une minute.\"}");
                return;
            }
            window.addLast(now);
        }
        if (hits.size() > 20_000) {
            hits.entrySet().removeIf(e -> {
                Long last = e.getValue().peekLast();
                return last == null || now - last > WINDOW_MS;
            });
        }
        chain.doFilter(request, response);
    }
}
