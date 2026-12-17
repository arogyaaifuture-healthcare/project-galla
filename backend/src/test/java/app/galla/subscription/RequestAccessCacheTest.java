package app.galla.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import app.galla.subscription.SubscriptionDtos.Access;
import app.galla.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequestAccessCacheTest {
  private final UserRepository users = mock(UserRepository.class);
  private final SubscriptionService subs = mock(SubscriptionService.class);
  private final UUID id = UUID.randomUUID();

  private static final class Tick extends Clock {
    long ms = 1_000_000;
    @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(java.time.ZoneId z) { return this; }
    @Override public Instant instant() { return Instant.ofEpochMilli(ms); }
    @Override public long millis() { return ms; }
  }

  @Test void off_by_default_asks_the_database_every_time() {
    when(users.gate(id)).thenReturn(new UserRepository.Gate(true, false));
    var c = new RequestAccessCache(users, subs, new Tick(), 0);
    c.gate(id); c.gate(id); c.gate(id);
    verify(users, times(3)).gate(id);
  }

  @Test void when_on_reuses_the_answer_until_it_expires_then_sees_the_change() {
    var clock = new Tick();
    when(users.gate(id)).thenReturn(new UserRepository.Gate(true, false), new UserRepository.Gate(false, false));
    when(subs.access(id)).thenReturn(new Access(true, "ACTIVE", true), new Access(false, "EXPIRED", false));
    var c = new RequestAccessCache(users, subs, clock, 5);
    assertThat(c.gate(id).active()).isTrue();
    assertThat(c.access(id).full()).isTrue();
    clock.ms += 4_000;
    assertThat(c.gate(id).active()).isTrue();
    assertThat(c.access(id).full()).isTrue();
    verify(users, times(1)).gate(id);
    clock.ms += 1_001;
    assertThat(c.gate(id).active()).isFalse();
    assertThat(c.access(id).full()).isFalse();
  }

  @Test void the_delay_is_capped_at_a_minute() {
    var clock = new Tick();
    when(users.gate(id)).thenReturn(new UserRepository.Gate(true, false), new UserRepository.Gate(false, false));
    var c = new RequestAccessCache(users, subs, clock, 100_000);
    c.gate(id); clock.ms += 61_000;
    assertThat(c.gate(id).active()).isFalse();
  }
}
