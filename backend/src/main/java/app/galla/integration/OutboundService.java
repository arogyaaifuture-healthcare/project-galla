package app.galla.integration;

public interface OutboundService {
  /** Sends the jobs that are due. Safe to call from several servers at once. Returns how many jobs were attempted. */
  int runDue();
}
