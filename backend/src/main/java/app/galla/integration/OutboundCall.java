package app.galla.integration;

/** One action to send to a platform. {@code jobType} is ACCEPT, REJECT, ACK_CANCEL and so on; {@code externalOrderId} is the platform's own id for the order. */
public record OutboundCall(String jobType, String externalStoreId, String externalOrderId, String payload) {}
