package app.galla.idempotency;

import app.galla.common.Problem;
import app.galla.security.SecurityConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Plan section 3: the Idempotency-Key header is required on POSTs that create money-affecting records.
 * Same key + same body replays the stored response; same key + different body is 422 IDEMPOTENCY_KEY_REUSED;

 * a request still being processed is 409 IDEMPOTENCY_IN_PROGRESS. Only successful responses are stored; a failed request can be corrected and retried with the same key.
=======
 * a request still being processed is 409 IDEMPOTENCY_IN_PROGRESS. Server errors are not stored, so the client may retry.
**/
@Component
public class IdempotencyFilter extends OncePerRequestFilter {
  /** Endpoints that require the header (plan section 8 and 18.9). */
  static final List<Pattern> GUARDED = List.of(
      Pattern.compile("^/api/v1/orders/[^/]+/kots$"), Pattern.compile("^/api/v1/orders/[^/]+/bills$"),
      Pattern.compile("^/api/v1/bills/[^/]+/payments$"), Pattern.compile("^/api/v1/day-closing/close$"),
      Pattern.compile("^/api/v1/platform/invoices/[^/]+/payments$"));
  private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{8,128}");
  private final IdempotencyStore store;
  public IdempotencyFilter(IdempotencyStore store) { this.store = store; }

  static boolean guarded(HttpServletRequest req) {
    if (!"POST".equals(req.getMethod())) return false;
    String p = req.getRequestURI();
    return GUARDED.stream().anyMatch(g -> g.matcher(p).matches());
  }

  @Override protected boolean shouldNotFilterAsyncDispatch() { return true; }
  /** Runs only inside the security chain, where the caller is known. */
  @org.springframework.context.annotation.Bean
  static org.springframework.boot.web.servlet.FilterRegistrationBean<IdempotencyFilter> noIdempotencyServletRegistration(IdempotencyFilter f) {
    var r = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(f); r.setEnabled(false); return r;
  }

  @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
    Authentication a = SecurityContextHolder.getContext().getAuthentication();
    if (!guarded(req) || a == null || !(a.getPrincipal() instanceof Jwt j)) { chain.doFilter(req, res); return; }
    String key = req.getHeader("Idempotency-Key");
    if (key == null || key.isBlank()) { SecurityConfig.json(res, 428, "IDEMPOTENCY_KEY_REQUIRED", "Send an Idempotency-Key header with this request"); return; }
    if (!KEY.matcher(key).matches()) { SecurityConfig.json(res, 400, "IDEMPOTENCY_KEY_INVALID", "Idempotency-Key must be 8-128 letters, digits or . _ : -"); return; }

    UUID user = UUID.fromString(j.getSubject());
    String endpoint = "POST " + req.getRequestURI();
    byte[] body = req.getInputStream().readAllBytes();
    String hash = sha256(body);
    var replayable = new ReplayableRequest(req, body);

    if (!store.claim(key, user, endpoint, hash)) {
      var prior = store.find(key, user, endpoint);
      if (prior.isEmpty()) { chain.doFilter(replayable, res); return; } // record vanished between calls; treat as new, unguarded
      var p = prior.get();
      if (!p.requestHash().equals(hash)) { SecurityConfig.json(res, 422, "IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used with a different request"); return; }
      if (p.status() == 0) { SecurityConfig.json(res, 409, "IDEMPOTENCY_IN_PROGRESS", "This request is still being processed. Retry shortly."); return; }
      res.setStatus(p.status()); res.setContentType(MediaType.APPLICATION_JSON_VALUE); res.setHeader("Idempotent-Replay", "true");
      if (p.body() != null) res.getWriter().write(p.body());
      return;
    }
    var wrapped = new ContentCachingResponseWrapper(res);
    try {
      chain.doFilter(replayable, wrapped);
    } catch (ServletException | IOException | RuntimeException e) { store.release(key, user, endpoint); throw e; }
    int status = wrapped.getStatus();
    if (status >= 400) store.release(key, user, endpoint); // only a success claims the key; a rejected request may be corrected and retried
    if (status >= 500) store.release(key, user, endpoint);
    else store.complete(key, user, endpoint, status, new String(wrapped.getContentAsByteArray(), StandardCharsets.UTF_8));
    wrapped.copyBodyToResponse();
  }

  static String sha256(byte[] b) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
}
