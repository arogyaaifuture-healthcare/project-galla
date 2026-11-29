package app.galla.common;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {
  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private static ResponseEntity<Problem> r(HttpStatus s, String code, String msg, List<Problem.FieldError> d) {
    return ResponseEntity.status(s).contentType(MediaType.parseMediaType(Problem.MEDIA_TYPE)).body(Problem.of(s.value(), Problem.titleFor(s.value()), code, msg, d));
  }
  @ExceptionHandler(ApiException.class) ResponseEntity<Problem> api(ApiException e) { return r(e.status(), e.code(), e.getMessage(), List.of()); }
  @ExceptionHandler(MethodArgumentNotValidException.class) ResponseEntity<Problem> invalid(MethodArgumentNotValidException e) {
    var d = e.getBindingResult().getFieldErrors().stream().map(f -> new Problem.FieldError(f.getField(), String.valueOf(f.getDefaultMessage()))).toList();
    return r(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Please correct the highlighted fields", d);
  }
  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class}) ResponseEntity<Problem> bad(Exception e) {
    return r(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The request could not be read", List.of());
  }
  @ExceptionHandler(AccessDeniedException.class) ResponseEntity<Problem> denied(AccessDeniedException e) { return r(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have permission for this action", List.of()); }
  @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<Problem> integrity(DataIntegrityViolationException e) {
    log.warn("integrity violation: {}", e.getMostSpecificCause().getMessage());
    return r(HttpStatus.CONFLICT, "CONFLICT", "This change conflicts with existing data", List.of());
  }
  @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class) ResponseEntity<Problem> noRoute(Exception e) { return r(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such resource", List.of()); }
  @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class) ResponseEntity<Problem> method(Exception e) { return r(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "This method is not allowed here", List.of()); }
  @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class) ResponseEntity<Problem> media(Exception e) { return r(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Send the request as application/json", List.of()); }
  @ExceptionHandler(org.springframework.web.bind.MissingRequestHeaderException.class) ResponseEntity<Problem> header(org.springframework.web.bind.MissingRequestHeaderException e) {
    boolean idem = "Idempotency-Key".equalsIgnoreCase(e.getHeaderName());
    return r(idem ? HttpStatus.valueOf(428) : HttpStatus.BAD_REQUEST, idem ? "IDEMPOTENCY_KEY_REQUIRED" : "BAD_REQUEST", idem ? "Send an Idempotency-Key header with this request" : "A required header is missing", List.of());
  }
  @ExceptionHandler(Exception.class) ResponseEntity<Problem> other(Exception e) {
    log.error("unhandled", e);
    return r(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "Something went wrong. Please try again.", List.of());
  }
}
