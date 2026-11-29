package app.galla.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.slf4j.MDC;

/** RFC 7807 problem document (plan section 3: type, title, status, code, detail, traceId, fieldErrors[]). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Problem(String type, String title, int status, String code, String detail, String traceId, List<FieldError> fieldErrors) {
  public static final String MEDIA_TYPE = "application/problem+json";
  public record FieldError(String field, String message) {}

  public static Problem of(int status, String title, String code, String detail, List<FieldError> fieldErrors) {
    return new Problem("https://galla.app/problems/" + code.toLowerCase().replace('_', '-'), title, status, code, detail, MDC.get(TraceIdFilter.MDC_KEY), fieldErrors);
  }
  public static Problem of(int status, String code, String detail) { return of(status, titleFor(status), code, detail, List.of()); }

  static String titleFor(int status) {
    return switch (status) {
      case 400 -> "Bad request"; case 401 -> "Unauthenticated"; case 402 -> "Payment required"; case 403 -> "Forbidden";
      case 404 -> "Not found"; case 409 -> "Conflict"; case 422 -> "Validation failed"; case 428 -> "Precondition required";
      default -> status >= 500 ? "Server error" : "Error";
    };
  }
}
