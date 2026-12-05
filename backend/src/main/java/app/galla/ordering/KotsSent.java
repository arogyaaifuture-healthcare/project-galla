package app.galla.ordering;
import java.util.List;
import java.util.UUID;

/** Published when kitchen tickets were created, so other parts (printing) can react after the order is saved without the order code knowing about them. */
public record KotsSent(UUID tenantId, UUID userId, List<UUID> kotIds) {}
