package app.galla.integration;

/** What a platform told us, in Galla's terms: a new order, or a status change of an order we already know. */
public record WebhookEvent(Kind kind, InboundOrder order, String externalOrderId, ExternalStatus status, String providerEventId, String reason) {
  public enum Kind { NEW_ORDER, STATUS }
  public static WebhookEvent newOrder(InboundOrder order) { return new WebhookEvent(Kind.NEW_ORDER, order, order.externalOrderId(), null, null, null); }
  public static WebhookEvent status(String externalOrderId, ExternalStatus status, String providerEventId, String reason) { return new WebhookEvent(Kind.STATUS, null, externalOrderId, status, providerEventId, reason); }
}
