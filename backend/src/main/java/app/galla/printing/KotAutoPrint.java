package app.galla.printing;
import app.galla.ordering.KotsSent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Queues a kitchen ticket for every new KOT that has an agent printer. It runs after the order is saved, so a printer problem can never stop an order from reaching the kitchen. */
@Component
class KotAutoPrint {
  private static final Logger LOG = LoggerFactory.getLogger(KotAutoPrint.class);
  private final PrintService print;
  KotAutoPrint(PrintService print) { this.print = print; }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT) @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void on(KotsSent e) {
    try { print.autoPrintKots(e.tenantId(), e.userId(), e.kotIds()); }
    catch (RuntimeException ex) { LOG.warn("Automatic kitchen ticket printing failed: {}", ex.toString()); }
  }
}
