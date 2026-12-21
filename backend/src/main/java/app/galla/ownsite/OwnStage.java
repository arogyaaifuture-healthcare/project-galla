package app.galla.ownsite;

import app.galla.ownsite.OwnSiteRepository.Progress;

/** What the guest sees after the restaurant accepts: preparing, ready, on the way, done. Worked out from the kitchen and delivery state, nothing stored. */
final class OwnStage {
  private OwnStage() {}

  static String of(Progress p, String type) {
    if (p == null) return "ACCEPTED";
    boolean delivery = "DELIVERY".equals(type);
    if ("PAID".equals(p.orderStatus()) || "CANCELLED".equals(p.orderStatus()) || "DELIVERED".equals(p.delivery())) return "DONE";
    if (delivery && "PICKED_UP".equals(p.delivery())) return "ON_THE_WAY";
    if (p.active() > 0 && p.ready() + p.served() == p.active()) return p.served() == p.active() && !delivery ? "DONE" : "READY";
    if (p.preparing() > 0 || p.ready() > 0 || p.served() > 0) return "PREPARING";
    return "ACCEPTED";
  }

  static String message(String stage, String type, int prep) {
    boolean delivery = "DELIVERY".equals(type);
    return switch (stage) {
      case "PREPARING" -> "The kitchen is making your order.";
      case "READY" -> delivery ? "Your order is ready. A rider will take it soon." : "Your order is ready. Please come to the counter to collect it.";
      case "ON_THE_WAY" -> "Your order is on the way.";
      case "DONE" -> delivery ? "Delivered. Enjoy your meal!" : "Thank you. Enjoy your meal!";
      default -> "Accepted. It should be ready in about " + prep + " minutes.";
    };
  }
}
