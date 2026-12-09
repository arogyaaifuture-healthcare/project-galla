package app.galla.offline;
import app.galla.offline.BillingPackDtos.BillingPack;
import java.util.UUID;

/** Gives a billing terminal the settings and taxes it needs to bill without internet. */
public interface BillingPackService { BillingPack pack(UUID tenant, UUID outlet); }
