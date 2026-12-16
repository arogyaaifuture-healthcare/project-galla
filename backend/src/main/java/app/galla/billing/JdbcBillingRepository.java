package app.galla.billing;
import app.galla.billing.BillCalculator.TaxComponent;
import app.galla.billing.BillingDtos.*;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcBillingRepository implements BillingRepository {
  private final JdbcClient db;
  JdbcBillingRepository(JdbcClient db) { this.db = db; }
  private static String m(BigDecimal v) { return v == null ? "0.00" : Money.round(v).toPlainString(); }
  private static String plain(BigDecimal v) { return v.stripTrailingZeros().toPlainString(); }

  @Override public boolean activeUser(UUID t, UUID u) { return db.sql("SELECT count(*) FROM users WHERE id=:u AND tenant_id=:t AND status='ACTIVE'").param("u", u).param("t", t).query(Integer.class).single() > 0; }
  @Override public List<TipStaffView> tipStaff(UUID t) {
    return db.sql("SELECT id, full_name, role FROM users WHERE tenant_id=:t AND status='ACTIVE' ORDER BY lower(full_name), id").param("t", t)
        .query((r, i) -> new TipStaffView(r.getObject("id", UUID.class), r.getString("full_name"), r.getString("role"))).list();
  }
  @Override public Optional<Settings> settings(UUID t, UUID o) {
    return db.sql("SELECT timezone, prices_include_tax, round_off_mode, service_charge_percent, service_charge_tax_profile_id, fiscal_year_start_month, cashier_discount_limit_percent, tips_enabled, nc_tax_mode, packaging_mode, packaging_flat_charge, packaging_order_types, packaging_tax_profile_id FROM outlets WHERE id=:o AND tenant_id=:t")
        .param("o", o).param("t", t).query((r, i) -> new Settings(o, r.getString("timezone"), r.getBoolean("prices_include_tax"), r.getString("round_off_mode"), r.getBigDecimal("service_charge_percent"),
            r.getObject("service_charge_tax_profile_id", UUID.class), r.getInt("fiscal_year_start_month"), r.getBigDecimal("cashier_discount_limit_percent"), r.getBoolean("tips_enabled"), r.getString("nc_tax_mode"), r.getString("packaging_mode"), r.getBigDecimal("packaging_flat_charge"),
            java.util.Arrays.asList((String[]) r.getArray("packaging_order_types").getArray()), r.getObject("packaging_tax_profile_id", UUID.class))).optional();
  }
  private static final org.springframework.jdbc.core.RowMapper<OrderRow> ORDER = (r, i) -> new OrderRow(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getInt("order_no"), r.getString("status"),
      r.getObject("business_date", java.time.LocalDate.class), r.getString("order_type"), r.getObject("customer_id", UUID.class));
  @Override public Optional<OrderRow> lockOrder(UUID t, UUID id) { return db.sql("SELECT id,outlet_id,order_no,status,business_date,order_type,customer_id FROM orders WHERE id=:id AND tenant_id=:t FOR UPDATE").param("id", id).param("t", t).query(ORDER).optional(); }
  @Override public Optional<OrderRow> order(UUID t, UUID id) { return db.sql("SELECT id,outlet_id,order_no,status,business_date,order_type,customer_id FROM orders WHERE id=:id AND tenant_id=:t").param("id", id).param("t", t).query(ORDER).optional(); }
  @Override public List<Billable> billable(UUID t, UUID order) {
    return db.sql("""
        SELECT i.id, i.name_snapshot, i.quantity, i.unit_price, i.tax_profile_id, i.combo_role, i.combo_parent_id, i.fixed_line_amount, coalesce(m.packaging_charge, 0) AS packaging
        FROM order_items i LEFT JOIN menu_items m ON m.id=i.menu_item_id
        WHERE i.order_id=:o AND i.tenant_id=:t AND i.status='ACTIVE'
          AND CASE WHEN i.combo_role='HEADER'
                   THEN EXISTS (SELECT 1 FROM order_items c WHERE c.combo_parent_id=i.id AND c.status='ACTIVE' AND NOT EXISTS (SELECT 1 FROM bill_lines l WHERE l.order_item_id=c.id AND l.active))
                   ELSE NOT EXISTS (SELECT 1 FROM bill_lines l WHERE l.order_item_id=i.id AND l.active) END
        ORDER BY i.created_at, i.id""").param("o", order).param("t", t)
        .query((r, i) -> new Billable(r.getObject("id", UUID.class), r.getString("name_snapshot"), r.getBigDecimal("quantity"), r.getBigDecimal("unit_price"), r.getObject("tax_profile_id", UUID.class),
            r.getString("combo_role"), r.getObject("combo_parent_id", UUID.class), r.getBigDecimal("fixed_line_amount"), r.getBigDecimal("packaging"))).list();
  }
  @Override public boolean flatPackagingBilled(UUID t, UUID order) {
    return db.sql("SELECT count(*) FROM bills WHERE order_id=:o AND tenant_id=:t AND packaging_kind='FLAT' AND status<>'VOID'").param("o", order).param("t", t).query(Integer.class).single() > 0;
  }
  @Override public List<TaxComponent> taxComponents(UUID t, UUID profile) {
    return db.sql("SELECT name, rate_percent FROM tax_components WHERE tenant_id=:t AND tax_profile_id=:p ORDER BY sort_order, name").param("t", t).param("p", profile)
        .query((r, i) -> new TaxComponent(r.getString("name"), r.getBigDecimal("rate_percent"))).list();
  }
  @Override public int nextBillSeq(UUID outlet, String series, String fy) {
    return db.sql("INSERT INTO bill_counters(outlet_id,series,fiscal_year,last_no) VALUES (:o,:s,:f,1) ON CONFLICT (outlet_id,series,fiscal_year) DO UPDATE SET last_no=bill_counters.last_no+1 RETURNING last_no")
        .param("o", outlet).param("s", series).param("f", fy).query(Integer.class).single();
  }
  @Override public UUID insertBill(UUID t, NewBill b) {
    return db.sql("""
        INSERT INTO bills(id,tenant_id,outlet_id,order_id,series,fiscal_year,bill_seq,bill_number,status,prices_include_tax,currency_code,subtotal,discount_type,discount_value,discount_total,discount_reason,
          service_charge_total,tax_total,total_before_round_off,round_off,grand_total,amount_paid,customer_name,customer_phone,generated_by,paid_at,
          seller_legal_name,seller_gstin,seller_state_code,seller_fssai_licence_no,document_title,is_complimentary,nc_reason_code,nc_tax_liability,coupon_id,coupon_code,packaging_charge_total,packaging_kind,delivery_charge_total)
        VALUES (gen_random_uuid(),:t,:o,:od,'B',:fy,:seq,:no,:st,:inc,(SELECT currency_code FROM outlets WHERE id=:o),:sub,:dt,:dv,:dtot,:dr,:sc,:tax,:bro,:ro,:gt,:paid,:cn,:cp,:by,
          CASE WHEN :isPaid THEN now() ELSE NULL END,
          (SELECT legal_name FROM outlets WHERE id=:o),(SELECT gstin FROM outlets WHERE id=:o),(SELECT state_code FROM outlets WHERE id=:o),
          (SELECT fssai_licence_no FROM outlets WHERE id=:o),(SELECT document_title FROM outlets WHERE id=:o),:nc,:ncr,:nct,CAST(:cid AS uuid),:cc,:pk,:pkk,:dlv)
        RETURNING id""")
        .param("t", t).param("o", b.outletId()).param("od", b.orderId()).param("fy", b.fiscalYear()).param("seq", b.seq()).param("no", b.number()).param("st", b.paid() ? "PAID" : "GENERATED")
        .param("inc", b.pricesIncludeTax()).param("sub", b.subtotal()).param("dt", b.discountType()).param("dv", b.discountValue()).param("dtot", b.discountTotal()).param("dr", b.discountReason())
        .param("sc", b.serviceChargeTotal()).param("tax", b.taxTotal()).param("bro", b.beforeRoundOff()).param("ro", b.roundOff()).param("gt", b.grandTotal())
        .param("paid", b.paid() ? b.grandTotal() : BigDecimal.ZERO).param("cn", b.customerName()).param("cp", b.customerPhone()).param("by", b.generatedBy()).param("isPaid", b.paid()).param("nc", b.complimentary()).param("ncr", b.ncReason()).param("nct", b.ncTaxLiability()).param("pk", b.packagingTotal()).param("pkk", b.packagingKind()).param("dlv", b.deliveryTotal() == null ? BigDecimal.ZERO : b.deliveryTotal()).param("cid", b.couponId()).param("cc", b.couponCode())
        .query(UUID.class).single();
  }
  @Override public void insertLine(UUID t, UUID bill, BillCalculator.BillLine l) {
    var id = db.sql("""
        INSERT INTO bill_lines(tenant_id,bill_id,line_no,line_type,order_item_id,name,quantity,unit_price,line_gross,discount_amount,taxable_amount,tax_amount,line_total,hsn_sac_code)
        VALUES (:t,:b,:n,:ty,:oi,:nm,:q,:up,:g,:d,:tx,:ta,:lt,(SELECT m.hsn_sac_code FROM order_items oi JOIN menu_items m ON m.id=oi.menu_item_id WHERE oi.id=:oi)) RETURNING id""")
        .param("t", t).param("b", bill).param("n", l.lineNo()).param("ty", l.type()).param("oi", l.orderItemId()).param("nm", l.name()).param("q", l.quantity()).param("up", l.unitPrice())
        .param("g", l.gross()).param("d", l.discount()).param("tx", l.taxable()).param("ta", l.tax()).param("lt", l.total()).query(UUID.class).single();
    for (var p : l.taxParts()) db.sql("INSERT INTO bill_line_taxes(bill_line_id,component_name,rate_percent,taxable_amount,tax_amount) VALUES (:l,:n,:r,:tx,:a)")
        .param("l", id).param("n", p.name()).param("r", p.rate()).param("tx", l.taxable()).param("a", p.amount()).update();
  }

  // ---- reading
  @Override public Optional<BillView> bill(UUID t, UUID id) { return load(t, "b.id=:x", id).stream().findFirst(); }
  @Override public List<BillView> billsForOrder(UUID t, UUID order) { return load(t, "b.order_id=:x", order); }
  private List<BillView> load(UUID t, String where, UUID x) {
    var heads = db.sql("""
        SELECT b.*, o.order_no, (SELECT ou.print_hsn FROM outlets ou WHERE ou.id=b.outlet_id) AS print_hsn,
          (SELECT coalesce(sum(p.tip_amount),0) FROM payments p WHERE p.bill_id=b.id AND p.status='SUCCESS') AS tip_total FROM bills b JOIN orders o ON o.id=b.order_id WHERE b.tenant_id=:t""" + " AND " + where + " ORDER BY b.bill_seq").param("t", t).param("x", x)
        .query((r, i) -> { var gt = r.getBigDecimal("grand_total"); var paid = r.getBigDecimal("amount_paid"); var vt = r.getBigDecimal("discount_value");
          var voided = "VOID".equals(r.getString("status"));
          return new Object[] {r.getObject("id", UUID.class), new BillView(r.getObject("id", UUID.class), r.getObject("order_id", UUID.class), r.getInt("order_no"), r.getString("bill_number"), r.getString("status"),
              r.getTimestamp("generated_at").toInstant(), ts(r.getTimestamp("paid_at")), r.getBoolean("prices_include_tax"), m(r.getBigDecimal("subtotal")), r.getString("discount_type"), vt == null ? null : plain(vt),
              m(r.getBigDecimal("discount_total")), r.getString("discount_reason"), m(r.getBigDecimal("service_charge_total")), m(r.getBigDecimal("tax_total")), m(r.getBigDecimal("round_off")), m(gt), m(paid),
              m(voided ? BigDecimal.ZERO : gt.subtract(paid).max(BigDecimal.ZERO)), r.getString("customer_name"), r.getString("customer_phone"), r.getString("void_reason"), List.<BillLineView>of(), List.<TaxPartView>of(), List.<PaymentView>of(), null, r.getString("coupon_code"), r.getBoolean("is_complimentary"), r.getString("nc_reason_code"),
              m(r.getBigDecimal("nc_tax_liability")), m(r.getBigDecimal("tip_total"))), new BillHeader(r.getString("document_title"), r.getString("seller_legal_name"), r.getString("seller_gstin"), r.getString("seller_fssai_licence_no"), r.getString("seller_state_code"), r.getBoolean("print_hsn"))}; }).list();
    var out = new ArrayList<BillView>();
    for (var h : heads) {
      var b = (BillView) h[1];
      var lines = lines(t, b.id());
      var summary = new java.util.TreeMap<String, BigDecimal[]>();     // component name + rate -> [rate, amount]
      for (var l : lines) for (var p : l.taxes()) summary.merge(p.name() + "|" + p.ratePercent(), new BigDecimal[] {new BigDecimal(p.ratePercent()), new BigDecimal(p.amount())}, (a, c) -> new BigDecimal[] {a[0], a[1].add(c[1])});
      var taxes = new ArrayList<TaxPartView>();
      for (var e : summary.entrySet()) taxes.add(new TaxPartView(e.getKey().substring(0, e.getKey().lastIndexOf('|')), plain(e.getValue()[0]), m(e.getValue()[1])));
      out.add(new BillView(b.id(), b.orderId(), b.orderNo(), b.billNumber(), b.status(), b.generatedAt(), b.paidAt(), b.pricesIncludeTax(), b.subtotal(), b.discountType(), b.discountValue(), b.discountTotal(), b.discountReason(),
          b.serviceChargeTotal(), b.taxTotal(), b.roundOff(), b.grandTotal(), b.amountPaid(), b.remaining(), b.customerName(), b.customerPhone(), b.voidReason(), lines, taxes, payments(t, b.id()), (BillHeader) h[2], b.couponCode(), b.complimentary(), b.ncReasonCode(), b.ncTaxLiability(), b.tipTotal()));
    }
    return out;
  }
  private static java.time.Instant ts(Timestamp t) { return t == null ? null : t.toInstant(); }
  private List<BillLineView> lines(UUID t, UUID bill) {
    Map<UUID, List<TaxPartView>> taxes = new HashMap<>();
    db.sql("SELECT x.bill_line_id, x.component_name, x.rate_percent, x.tax_amount FROM bill_line_taxes x JOIN bill_lines l ON l.id=x.bill_line_id WHERE l.bill_id=:b AND l.tenant_id=:t ORDER BY x.component_name")
        .param("b", bill).param("t", t).query((r, i) -> { taxes.computeIfAbsent(r.getObject("bill_line_id", UUID.class), k -> new ArrayList<>()).add(new TaxPartView(r.getString("component_name"), plain(r.getBigDecimal("rate_percent")), m(r.getBigDecimal("tax_amount")))); return 0; }).list();
    return db.sql("SELECT * FROM bill_lines WHERE bill_id=:b AND tenant_id=:t ORDER BY line_no").param("b", bill).param("t", t)
        .query((r, i) -> new BillLineView(r.getInt("line_no"), r.getString("line_type"), r.getObject("order_item_id", UUID.class), r.getString("name"), plain(r.getBigDecimal("quantity")), m(r.getBigDecimal("unit_price")),
            m(r.getBigDecimal("line_gross")), m(r.getBigDecimal("discount_amount")), m(r.getBigDecimal("taxable_amount")), m(r.getBigDecimal("tax_amount")), m(r.getBigDecimal("line_total")), r.getString("hsn_sac_code"),
            taxes.getOrDefault(r.getObject("id", UUID.class), List.of()))).list();
  }
  private List<PaymentView> payments(UUID t, UUID bill) {
    return db.sql("SELECT p.id, p.method, p.amount, p.tendered_amount, p.change_amount, p.status, p.reference, p.created_at, p.tip_amount, (SELECT u.full_name FROM users u WHERE u.id=p.tip_staff_id) AS tip_staff FROM payments p WHERE p.bill_id=:b AND p.tenant_id=:t ORDER BY p.created_at, p.id").param("b", bill).param("t", t)
        .query((r, i) -> new PaymentView(r.getObject("id", UUID.class), r.getString("method"), m(r.getBigDecimal("amount")), r.getBigDecimal("tendered_amount") == null ? null : m(r.getBigDecimal("tendered_amount")),
            r.getBigDecimal("change_amount") == null ? null : m(r.getBigDecimal("change_amount")), r.getString("status"), r.getString("reference"), r.getTimestamp("created_at").toInstant(), m(r.getBigDecimal("tip_amount")), r.getString("tip_staff"))).list();
  }

  @Override public Optional<BillRow> lockBill(UUID t, UUID id) {
    return db.sql("SELECT id,order_id,outlet_id,status,grand_total,bill_number FROM bills WHERE id=:id AND tenant_id=:t FOR UPDATE").param("id", id).param("t", t)
        .query((r, i) -> new BillRow(r.getObject("id", UUID.class), r.getObject("order_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("status"), r.getBigDecimal("grand_total"), r.getString("bill_number"))).optional();
  }
  @Override public Optional<UpiAccount> usableAccount(UUID t, UUID outlet, UUID accountId) {
    return db.sql("SELECT id, label, vpa, payee_name FROM outlet_payment_accounts WHERE tenant_id=:t AND outlet_id=:o AND active AND vpa IS NOT NULL AND qr_mode='GENERATED' AND (CAST(:a AS uuid) IS NULL AND is_default OR id=CAST(:a AS uuid))")
        .param("t", t).param("o", outlet).param("a", accountId).query((r, i) -> new UpiAccount(r.getObject("id", UUID.class), r.getString("label"), r.getString("vpa"), r.getString("payee_name"))).optional();
  }
  @Override public UUID insertPendingUpi(UUID t, UUID outlet, UUID bill, BigDecimal amount, String qr, java.time.Instant expires, UUID account, UUID by, UUID shift, BigDecimal tip, UUID tipStaff) {
    return db.sql("""
        INSERT INTO payments(id,tenant_id,outlet_id,bill_id,method,amount,status,confirmation,qr_payload,expires_at,payment_account_id,created_by,shift_id,tip_amount,tip_staff_id)
        VALUES (gen_random_uuid(),:t,:o,:b,'UPI',:a,'PENDING','MANUAL',:q,:e,:acc,:by,CAST(:sh AS uuid),:tip,CAST(:ts AS uuid)) RETURNING id""")
        .param("t", t).param("o", outlet).param("b", bill).param("a", amount).param("q", qr).param("e", java.sql.Timestamp.from(expires)).param("acc", account).param("by", by).param("sh", shift).param("tip", tip).param("ts", tipStaff).query(UUID.class).single();
  }
  @Override public int failPending(UUID t, UUID bill) { return db.sql("UPDATE payments SET status='FAILED' WHERE bill_id=:b AND tenant_id=:t AND method='UPI' AND status='PENDING'").param("b", bill).param("t", t).update(); }
  @Override public Optional<PendingPayment> payment(UUID t, UUID id) {
    return db.sql("SELECT id, bill_id, outlet_id, method, amount, status, expires_at FROM payments WHERE id=:id AND tenant_id=:t").param("id", id).param("t", t)
        .query((r, i) -> new PendingPayment(r.getObject("id", UUID.class), r.getObject("bill_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("method"), r.getBigDecimal("amount"), r.getString("status"),
            r.getTimestamp("expires_at") == null ? null : r.getTimestamp("expires_at").toInstant())).optional();
  }
  @Override public void confirmUpi(UUID t, UUID payment, UUID by, String reference) {
    db.sql("UPDATE payments SET status='SUCCESS', confirmed_by=:by, confirmed_at=now(), reference=coalesce(:r, reference) WHERE id=:id AND tenant_id=:t AND status='PENDING'").param("by", by).param("r", reference).param("id", payment).param("t", t).update();
  }
  @Override public void setPaymentStatus(UUID t, UUID payment, String status) { db.sql("UPDATE payments SET status=:s WHERE id=:id AND tenant_id=:t").param("s", status).param("id", payment).param("t", t).update(); }
  @Override public int expirePending(java.time.Instant now) { return db.sql("UPDATE payments SET status='EXPIRED' WHERE method='UPI' AND status='PENDING' AND expires_at < :now").param("now", java.sql.Timestamp.from(now)).update(); }
  @Override public BigDecimal paidSoFar(UUID t, UUID bill) { return db.sql("SELECT COALESCE(sum(amount),0) FROM payments WHERE bill_id=:b AND tenant_id=:t AND status='SUCCESS'").param("b", bill).param("t", t).query(BigDecimal.class).single(); }
  @Override public UUID insertPayment(UUID t, NewPayment p) {
    return db.sql("""
        INSERT INTO payments(id,tenant_id,outlet_id,bill_id,method,amount,tendered_amount,change_amount,status,reference,created_by,confirmed_at,confirmed_by,shift_id,tip_amount,tip_staff_id,customer_id,loyalty_points)
        VALUES (gen_random_uuid(),:t,:o,:b,:m,:a,:te,:c,'SUCCESS',:r,:by,now(),:by,CAST(:sh AS uuid),:tip,CAST(:ts AS uuid),CAST(:cu AS uuid),CAST(:lp AS integer)) RETURNING id""")
        .param("t", t).param("o", p.outletId()).param("b", p.billId()).param("m", p.method()).param("a", p.amount()).param("te", p.tendered()).param("c", p.change()).param("r", p.reference()).param("by", p.by()).param("sh", p.shiftId()).param("tip", p.tip()).param("ts", p.tipStaff()).param("cu", p.customerId()).param("lp", p.loyaltyPoints())
        .query(UUID.class).single();
  }
  @Override public void markPaid(UUID t, UUID bill, BigDecimal paid) { db.sql("UPDATE bills SET status='PAID', paid_at=now(), amount_paid=:p, version=version+1 WHERE id=:b AND tenant_id=:t").param("p", paid).param("b", bill).param("t", t).update(); }
  @Override public void setAmountPaid(UUID t, UUID bill, BigDecimal paid) { db.sql("UPDATE bills SET amount_paid=:p, version=version+1 WHERE id=:b AND tenant_id=:t").param("p", paid).param("b", bill).param("t", t).update(); }
  @Override public void voidBill(UUID t, UUID bill, UUID by, String reason) {
    failPending(t, bill);
    db.sql("UPDATE bill_lines SET active=false WHERE bill_id=:b AND tenant_id=:t").param("b", bill).param("t", t).update();
    db.sql("UPDATE bills SET status='VOID', voided_by=:u, voided_at=now(), void_reason=:r, version=version+1 WHERE id=:b AND tenant_id=:t").param("u", by).param("r", reason).param("b", bill).param("t", t).update();
  }
  @Override public void refundPayments(UUID t, UUID bill) { db.sql("UPDATE payments SET status='REFUNDED' WHERE bill_id=:b AND tenant_id=:t AND status='SUCCESS'").param("b", bill).param("t", t).update(); }

  @Override public int activeItemCount(UUID t, UUID o) { return db.sql("SELECT count(*) FROM order_items WHERE order_id=:o AND tenant_id=:t AND status='ACTIVE' AND combo_role<>'HEADER'").param("o", o).param("t", t).query(Integer.class).single(); }
  @Override public int billedActiveItemCount(UUID t, UUID o) {
    return db.sql("SELECT count(*) FROM order_items i WHERE i.order_id=:o AND i.tenant_id=:t AND i.status='ACTIVE' AND i.combo_role<>'HEADER' AND EXISTS (SELECT 1 FROM bill_lines l WHERE l.order_item_id=i.id AND l.active)").param("o", o).param("t", t).query(Integer.class).single();
  }
  @Override public int unpaidBillCount(UUID t, UUID o) { return db.sql("SELECT count(*) FROM bills WHERE order_id=:o AND tenant_id=:t AND status='GENERATED'").param("o", o).param("t", t).query(Integer.class).single(); }
  @Override public void setOrderStatus(UUID t, UUID o, String s) {
    db.sql("UPDATE orders SET status=:s, updated_at=now(), version=version+1, closed_at=CASE WHEN CAST(:s AS text)='PAID' THEN now() ELSE NULL END WHERE id=:o AND tenant_id=:t").param("s", s).param("o", o).param("t", t).update();
  }
  @Override public Optional<String> orderStatus(UUID t, UUID o) { return db.sql("SELECT status FROM orders WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(String.class).optional(); }
}
