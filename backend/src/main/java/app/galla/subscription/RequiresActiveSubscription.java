package app.galla.subscription;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a mutating restaurant endpoint that creates or changes business data (orders, items, KOTs, bills, staff ...).
 * It is refused with 402 SUBSCRIPTION_INACTIVE once the trial or plan has ended beyond grace (plan 18.4, READ_ONLY_SETTLE).
 * Every mutating controller method outside the platform package must carry this or {@link AllowedWhenInactive}; ArchitectureTest proves it.
 */
@Documented @Retention(RetentionPolicy.RUNTIME) @Target({ElementType.METHOD})
public @interface RequiresActiveSubscription {}
