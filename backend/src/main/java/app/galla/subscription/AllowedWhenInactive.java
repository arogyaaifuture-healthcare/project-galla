package app.galla.subscription;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A mutating endpoint that must keep working after the subscription ends: sign-in/out, paying, support and feedback, settling bills that already exist, day close. */
@Documented @Retention(RetentionPolicy.RUNTIME) @Target({ElementType.METHOD})
public @interface AllowedWhenInactive {}
