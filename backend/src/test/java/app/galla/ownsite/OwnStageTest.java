package app.galla.ownsite;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.ownsite.OwnSiteRepository.Progress;
import org.junit.jupiter.api.Test;

class OwnStageTest {
  private static Progress p(String order, int active, int preparing, int ready, int served, String delivery) { return new Progress(order, active, preparing, ready, served, delivery); }

  @Test void takeawayMovesFromAcceptedToDone() {
    assertEquals("ACCEPTED", OwnStage.of(p("OPEN", 2, 0, 0, 0, null), "TAKEAWAY"));
    assertEquals("PREPARING", OwnStage.of(p("OPEN", 2, 1, 0, 0, null), "TAKEAWAY"));
    assertEquals("PREPARING", OwnStage.of(p("OPEN", 2, 0, 1, 0, null), "TAKEAWAY"), "one dish ready is not an order ready");
    assertEquals("READY", OwnStage.of(p("OPEN", 2, 0, 2, 0, null), "TAKEAWAY"));
    assertEquals("DONE", OwnStage.of(p("OPEN", 2, 0, 0, 2, null), "TAKEAWAY"));
    assertEquals("DONE", OwnStage.of(p("PAID", 2, 0, 0, 2, null), "TAKEAWAY"));
  }
  @Test void deliveryHasARiderStageAndEndsWhenDelivered() {
    assertEquals("READY", OwnStage.of(p("OPEN", 1, 0, 0, 1, "READY"), "DELIVERY"), "served from the kitchen is still waiting for the rider");
    assertEquals("ON_THE_WAY", OwnStage.of(p("OPEN", 1, 0, 0, 1, "PICKED_UP"), "DELIVERY"));
    assertEquals("DONE", OwnStage.of(p("PAID", 1, 0, 0, 1, "DELIVERED"), "DELIVERY"));
  }
  @Test void unknownProgressStaysAccepted() { assertEquals("ACCEPTED", OwnStage.of(null, "TAKEAWAY")); }
}
