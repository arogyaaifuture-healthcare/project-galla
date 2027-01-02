import { pollEvery } from "../../lib/poll";
import { TileBoard, Tile } from "../../components/TileBoard";
import GuestOrdersBar from "./GuestOrdersBar";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError } from "../../lib/api";
import { rupees } from "../../lib/format";
import { orderCreationStarted, orderCreationFinished, playActionSound } from "../../lib/actionSounds";
import OrderScreen from "./OrderScreen";
import type { Area, Outlet, OrderSummary, Table } from "./types";
import { orderLabel } from './orderLabel'
import AttentionOrders from './AttentionOrders'

const msg = (e: unknown) =>
  e instanceof ApiError ? e.message : "Something went wrong. Please try again.";
const STATUS: Record<string, string> = {
  FREE: "Free",
  OCCUPIED: "Running",
  BILL_PENDING: "Bill pending",
};
const TOP_ITEMS_PER_PAGE = 3;
const TABLES_PER_PAGE = 8;
const ORDERS_PER_PAGE = 5;
const DASH_ORDER = ["stats", "cash", "tables", "loose", "top", "attention", "channels", "hourly"];

type DailySales = {
  date: string;
  sales: { grandTotal: string };
  bills: {
    count: number;
    paidCount: number;
    unpaidCount: number;
    voidedCount: number;
  };
  collected: string;
  outstanding: string;
  byPaymentMethod: { method: string; amount: string }[];
  byOrderType: { type: string; bills: number; amount: string }[];
  topItems: { name: string; quantity: string; amount: string }[];
};
type HourlySale = { hour: number; bills: number; amount: string };
type KitchenBoard = {
  serverTime: string;
  stations: {
    id: string | null;
    name: string;
    cards: {
      kotId: string;
      kotNo: number;
      orderId: string;
      orderNo: number;
      orderType: string;
      tableName: string | null;
      ageMinutes: number;
      level: "NORMAL" | "WARN" | "LATE" | "DONE";
      items: { id: string; name: string; status: string }[];
    }[];
  }[];
};
const CHANNELS = [
  { type: "DINE_IN", label: "Dine-in" },
  { type: "TAKEAWAY", label: "Takeaway" },
  { type: "DELIVERY", label: "Delivery" },
];
const KITCHEN_ALERT_PRIORITY: Record<string, number> = {
  Late: 0,
  Warning: 1,
  "Ready to serve": 2,
};

function elapsedTime(createdAt: string) {
  const timestamp = Date.parse(createdAt);
  if (!Number.isFinite(timestamp)) return "Time unavailable";
  const minutes = Math.max(0, Math.floor((Date.now() - timestamp) / 60000));
  return minutes < 60
    ? `${minutes}m`
    : `${Math.floor(minutes / 60)}h ${minutes % 60}m`;
}

function hourLabel(hour: number) {
  const suffix = hour < 12 ? "am" : "pm";
  const displayHour = hour % 12 || 12;
  return `${displayHour}${suffix}`;
}

function methodLabel(method: string) {
  if (method === "UPI") return method;
  return method
    .toLowerCase()
    .replace(/_/g, " ")
    .replace(/^./, (c) => c.toUpperCase());
}

function orderLocation(order: Pick<OrderSummary, "orderType" | "tableName">) {
  return order.orderType === "DINE_IN"
    ? order.tableName
      ? `Table ${order.tableName}`
      : "Dine-in"
    : methodLabel(order.orderType);
}

/** POS dashboard: daily business metrics, quick order actions, and the live floor. */
export default function PosPage({
  role,
  restaurant,
}: {
  role: string;
  restaurant: string;
}) {
  const canViewSales = role === "OWNER" || role === "MANAGER";
  const [outlet, setOutlet] = useState<Outlet | null>(null);
  const [outletInfo, setOutletInfo] = useState<
    import("./BillSheet").BillOutlet | undefined
  >();
  const [areas, setAreas] = useState<Area[]>([]);
  const [tables, setTables] = useState<Table[]>([]);
  const [orders, setOrders] = useState<OrderSummary[]>([]);
  const [area, setArea] = useState<string>("all");
  const [open, setOpen] = useState<string | null>(null);
  const [orderPage, setOrderPage] = useState(0);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [dailySales, setDailySales] = useState<DailySales | null>(null);
  const [dailySalesError, setDailySalesError] = useState<string | null>(null);
  const [dailySalesLoading, setDailySalesLoading] = useState(canViewSales);
  const [hourlySales, setHourlySales] = useState<HourlySale[]>([]);
  const [hourlySalesError, setHourlySalesError] = useState<string | null>(null);
  const [hourlySalesLoading, setHourlySalesLoading] = useState(canViewSales);
  const [kitchenBoard, setKitchenBoard] = useState<KitchenBoard | null>(null);
  const [kitchenError, setKitchenError] = useState<string | null>(null);
  const [kitchenLoading, setKitchenLoading] = useState(true);
  const [topItemsPage, setTopItemsPage] = useState(0);
  const [tablePage, setTablePage] = useState(0);
  // A takeaway/delivery order with nothing added yet is not an order: it stays off the list until the first item goes in.
  const isEmptyLoose = (o: OrderSummary) => o.orderType !== "DINE_IN" && o.status === "OPEN" && o.itemCount === 0;
  const loose = orders.filter((o) => o.orderType !== "DINE_IN" && !isEmptyLoose(o));
  const orderPageCount = Math.max(1, Math.ceil(loose.length / ORDERS_PER_PAGE));
  const currentOrderPage = Math.min(orderPage, orderPageCount - 1);
  const visibleLooseOrders = loose.slice(
    currentOrderPage * ORDERS_PER_PAGE,
    (currentOrderPage + 1) * ORDERS_PER_PAGE,
  );
  const topItems = dailySales?.topItems ?? [];
  const topItemsPageCount = Math.max(
    1,
    Math.ceil(topItems.length / TOP_ITEMS_PER_PAGE),
  );
  const currentTopItemsPage = Math.min(topItemsPage, topItemsPageCount - 1);
  const topItemsStart = currentTopItemsPage * TOP_ITEMS_PER_PAGE;
  const visibleTopItems = topItems.slice(
    topItemsStart,
    topItemsStart + TOP_ITEMS_PER_PAGE,
  );
  const channels = CHANNELS.map((channel) => {
    const data = dailySales?.byOrderType.find(
      (row) => row.type === channel.type,
    );
    return {
      ...channel,
      bills: data?.bills ?? 0,
      amount: data?.amount ?? "0.00",
    };
  });
  const hourlyByHour = new Map(
    hourlySales.map((row) => [row.hour, row] as const),
  );
  const hourlyBars = Array.from({ length: 24 }, (_, hour) => ({
    hour,
    bills: hourlyByHour.get(hour)?.bills ?? 0,
    amount: hourlyByHour.get(hour)?.amount ?? "0.00",
    value: Number(hourlyByHour.get(hour)?.amount ?? 0),
  }));
  const hourlyPeak = Math.max(0, ...hourlyBars.map((row) => row.value));
  const peakSalesHour = hourlyBars.reduce(
    (peak, row) => (row.value > peak.value ? row : peak),
    hourlyBars[0],
  );
  const openOrdersNeedingAttention = orders
    .filter((order) => order.status === "OPEN" && !isEmptyLoose(order))
    .sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt))
    .slice(0, 3);
  const kitchenAlerts = (kitchenBoard?.stations ?? [])
    .flatMap((station) =>
      station.cards.flatMap((card) => {
        const label =
          card.level === "LATE"
            ? "Late"
            : card.level === "WARN"
              ? "Warning"
              : card.items.some((item) => item.status === "READY")
                ? "Ready to serve"
                : null;
        return label ? [{ station: station.name, card, label }] : [];
      }),
    )
    .sort((a, b) => {
      return (
        KITCHEN_ALERT_PRIORITY[a.label] - KITCHEN_ALERT_PRIORITY[b.label] ||
        b.card.ageMinutes - a.card.ageMinutes
      );
    })
    .slice(0, 3);

  const refresh = useCallback(async (o: Outlet) => {
    try {
      const [a, t, running, billed] = await Promise.all([
        api<Area[]>("/floor/areas?outletId=" + o.id),
        api<Table[]>("/floor/tables?outletId=" + o.id),
        api<OrderSummary[]>(`/orders?outletId=${o.id}&status=OPEN`),
        api<OrderSummary[]>(`/orders?outletId=${o.id}&status=BILLED`),
      ]);
      const nextOrders = [...running, ...billed];
      const nextPageCount = Math.ceil(
        nextOrders.filter((order) => order.orderType !== "DINE_IN").length /
          ORDERS_PER_PAGE,
      );
      setAreas(a.filter((x) => x.active));
      setTables(t.filter((x) => x.active));
      setOrders(nextOrders);
      setOrderPage((page) => Math.min(page, Math.max(0, nextPageCount - 1)));
    } catch (e) {
      setError(msg(e));
    } finally {
      setLoading(false);
    }
  }, []);
  useEffect(() => {
    api<Outlet[]>("/outlets")
      .then((l) => {
        if (!l.length) {
          setError("No outlet found for this restaurant.");
          setDailySalesLoading(false);
          setLoading(false);
          return;
        }
        setOutlet(l[0]);
        api<import("./BillSheet").BillOutlet>("/outlets/" + l[0].id)
          .then((d) => setOutletInfo(d && !Array.isArray(d) ? d : undefined))
          .catch(() => undefined);
        return refresh(l[0]);
      })
      .catch((e) => {
        setError(msg(e));
        setDailySalesLoading(false);
        setLoading(false);
      });
  }, [refresh]);
  useEffect(() => {
    if (!outlet || open) return;
    return pollEvery(() => void refresh(outlet), 15000);
  }, [outlet, open, refresh]);
  useEffect(() => {
    if (!outlet || open || !canViewSales) return;
    let active = true;
    const loadSales = async () => {
      setDailySalesLoading(true);
      setHourlySalesLoading(true);
      const [salesResult, hourlyResult] = await Promise.allSettled([
        api<DailySales>(`/reports/daily-sales?outletId=${outlet.id}`),
        api<HourlySale[]>(`/reports/hourly?outletId=${outlet.id}`),
      ]);
      if (active) {
        if (salesResult.status === "fulfilled") {
          const summary = salesResult.value;
          setDailySales(summary);
          setDailySalesError(null);
          const nextPageCount = Math.ceil(
            summary.topItems.length / TOP_ITEMS_PER_PAGE,
          );
          setTopItemsPage((page) =>
            Math.min(page, Math.max(0, nextPageCount - 1)),
          );
        } else {
          setDailySalesError(msg(salesResult.reason));
        }
        if (hourlyResult.status === "fulfilled") {
          setHourlySales(hourlyResult.value);
          setHourlySalesError(null);
        } else {
          setHourlySalesError(msg(hourlyResult.reason));
        }
        setDailySalesLoading(false);
        setHourlySalesLoading(false);
      }
    };
    void loadSales();
    const id = window.setInterval(() => void loadSales(), 60000);
    return () => {
      active = false;
      window.clearInterval(id);
    };
  }, [outlet, open, canViewSales]);
  useEffect(() => {
    if (!outlet || open) return;
    let active = true;
    const loadKitchenBoard = async () => {
      setKitchenLoading(true);
      try {
        const board = await api<KitchenBoard>(
          `/kitchen/board?outletId=${outlet.id}`,
        );
        if (active) {
          setKitchenBoard(board);
          setKitchenError(null);
        }
      } catch (e) {
        if (active) setKitchenError(msg(e));
      } finally {
        if (active) setKitchenLoading(false);
      }
    };
    void loadKitchenBoard();
    const stopPoll = pollEvery(() => void loadKitchenBoard(), 15000);
    return () => {
      active = false;
      stopPoll();
    };
  }, [outlet, open]);

  const shown = tables.filter((t) => area === "all" || t.areaId === area);
  const tablePageCount = Math.max(
    1,
    Math.ceil(shown.length / TABLES_PER_PAGE),
  );
  const currentTablePage = Math.min(tablePage, tablePageCount - 1);
  const tablePageStart = currentTablePage * TABLES_PER_PAGE;
  const visibleTables = shown.slice(
    tablePageStart,
    tablePageStart + TABLES_PER_PAGE,
  );

  async function start(body: Record<string, unknown>) {
    if (!outlet) return;
    if (body.orderType === "TAKEAWAY" || body.orderType === "DELIVERY") {
      const empty = orders.find((o) => o.orderType === body.orderType && isEmptyLoose(o));
      if (empty) { setOpen(empty.id); return; }   // clicking again must not pile up blank orders
    }
    setError(null);
    orderCreationStarted();
    let createdId: string | undefined;
    try {
      const d = await api<{ order: OrderSummary }>("/orders", {
        method: "POST",
        body: JSON.stringify({ outletId: outlet.id, ...body }),
      });
      createdId = d.order.id;
      playActionSound("order");
      setOpen(d.order.id);
    } catch (e) {
      setError(msg(e));
      await refresh(outlet);
    } finally {
      orderCreationFinished(createdId);
    }
  }
  if (loading) return <p role="status">Loading tables…</p>;
  if (open && outlet)
    return (
      <OrderScreen
        orderId={open}
        outletId={outlet.id}
        restaurant={restaurant || outlet.name}
        outletInfo={outletInfo}
        role={role}
        tables={tables}
        onBack={() => {
          setOpen(null);
          void refresh(outlet);
        }}
      />
    );
  const looseOpenOrders = loose.filter((o) => o.status === "OPEN").length;
  const looseBillPendingOrders = loose.filter(
    (o) => o.status === "BILLED",
  ).length;
  const openOrders = orders.filter((o) => o.status === "OPEN" && !isEmptyLoose(o)).length;
  const freeTables = tables.filter((t) => t.status === "FREE").length;
  const occupiedTables = tables.filter((t) => t.status === "OCCUPIED").length;
  const billPendingTables = tables.filter(
    (t) => t.status === "BILL_PENDING",
  ).length;
  const busyTables = occupiedTables + billPendingTables;
  const floorOccupancy = tables.length
    ? Math.round((busyTables / tables.length) * 100)
    : null;

  return (
    <section className="pos-dashboard" aria-label="Dashboard">
      {outlet && <GuestOrdersBar outletId={outlet.id} onChanged={() => void refresh(outlet)} />}
      <header className="pos-dashboard-header">
        <div>
          <h2>Dashboard</h2>
          <p>{outlet?.name ?? restaurant} · Today at a glance</p>
        </div>
        <div
          className="pos-dashboard-partners"
          role="group"
          aria-label="Online order platform availability"
        >
          <div className="pos-dashboard-partner zomato">
            <span className="pos-dashboard-partner-mark" aria-hidden="true">
              Z
            </span>
            <span className="pos-dashboard-partner-copy">
              <strong>Zomato</strong>
              <small>Coming soon</small>
            </span>
          </div>
          <div className="pos-dashboard-partner swiggy">
            <span className="pos-dashboard-partner-mark" aria-hidden="true">
              S
            </span>
            <span className="pos-dashboard-partner-copy">
              <strong>Swiggy</strong>
              <small>Coming soon</small>
            </span>
          </div>
        </div>
        <div className="pos-dashboard-actions">
          <button
            className="btn primary"
            onClick={() => start({ orderType: "TAKEAWAY" })}
          >
            New takeaway
          </button>
          <button
            className="btn"
            onClick={() => start({ orderType: "DELIVERY" })}
          >
            New delivery
          </button>
        </div>
      </header>
      {error && (
        <div role="alert" className="alert">
          {error}
        </div>
      )}
      {dailySalesError && (
        <div role="alert" className="alert">
          Sales summary unavailable: {dailySalesError}
        </div>
      )}
      <TileBoard storageKey={`galla:dash-order:${role}`} defaultOrder={DASH_ORDER} className="pos-dashboard-content">
<Tile id="stats" title="Today at a glance" wide>
      <section className="pos-dashboard-stats" aria-label="Today's overview">
        {canViewSales && (
          <article
            className="pos-dashboard-stat sales"
            aria-label="Today's sales"
          >
            <span>Today's sales</span>
            <strong>
              {dailySalesLoading && !dailySales
                ? "…"
                : dailySales
                  ? rupees(dailySales.sales.grandTotal)
                  : "—"}
            </strong>
            <small>
              {dailySales?.date
                ? `Business date ${dailySales.date}`
                : "Total billed today"}
            </small>
          </article>
        )}
        <article className="pos-dashboard-stat orders" aria-label="Open orders">
          <span>Open orders</span>
          <strong>{openOrders}</strong>
          <small>Orders being prepared or served</small>
        </article>
        <article className="pos-dashboard-stat free" aria-label="Free tables">
          <span>Free tables</span>
          <strong>{freeTables}</strong>
          <small>Ready for the next guests</small>
        </article>
        <article className="pos-dashboard-stat busy" aria-label="Busy tables">
          <span>Busy tables</span>
          <strong>{busyTables}</strong>
          <small>
            {floorOccupancy === null
              ? "No tables configured"
              : `${billPendingTables} bill pending · ${floorOccupancy}% occupied`}
          </small>
        </article>
      </section>
</Tile>
<Tile id="cash" title="Cash collected & outstanding">
          {canViewSales && (
            <section
              className="pos-dashboard-card pos-dashboard-cash"
              aria-label="Cash and bills"
            >
              <div className="pos-dashboard-section-head">
                <div>
                  <h3>Cash collected &amp; outstanding</h3>
                  <p>Today’s collection and bill status</p>
                </div>
              </div>
              {dailySalesLoading && !dailySales ? (
                <p role="status" className="pos-dashboard-empty">
                  Loading collection totals…
                </p>
              ) : dailySalesError && !dailySales ? (
                <p className="pos-dashboard-empty">
                  Collection totals are unavailable.
                </p>
              ) : dailySales ? (
                <>
                  <div
                    className="pos-dashboard-sales-breakdown"
                    aria-label="Sales collection"
                  >
                    <span>
                      <small>Collected</small>
                      <strong>{rupees(dailySales.collected)}</strong>
                    </span>
                    <span>
                      <small>Outstanding</small>
                      <strong>{rupees(dailySales.outstanding)}</strong>
                    </span>
                  </div>
                  <div className="pos-dashboard-bill-details">
                    <small>
                      Bills: {dailySales.bills.paidCount} paid ·{" "}
                      {dailySales.bills.unpaidCount} unpaid ·{" "}
                      {dailySales.bills.voidedCount} voided
                    </small>
                    <div className="pos-dashboard-payment-methods">
                      {dailySales.byPaymentMethod.length ? (
                        dailySales.byPaymentMethod.map((payment) => (
                          <span key={payment.method}>
                            {methodLabel(payment.method)}{" "}
                            {rupees(payment.amount)}
                          </span>
                        ))
                      ) : (
                        <span>No successful payments yet</span>
                      )}
                    </div>
                  </div>
                </>
              ) : null}
            </section>
          )}
</Tile>
<Tile id="tables" title="Table overview" wide>
          <section
            className="pos-dashboard-card pos-dashboard-tables"
            aria-label="Tables"
          >
            <div className="pos-dashboard-section-head">
              <div>
                <h3>Table overview</h3>
                <p>
                  {tables.length
                    ? `${freeTables} free · ${occupiedTables} running · ${billPendingTables} bill pending · ${floorOccupancy}% occupied`
                    : "No active tables"}
                </p>
              </div>
              <span className="pos-dashboard-live">
                <i /> Live floor
              </span>
            </div>
            {tables.length === 0 ? (
              <div className="pos-dashboard-empty pos-dashboard-floor-empty">
                <strong>
                  {areas.length === 0
                    ? "No active dining areas"
                    : "No active tables"}
                </strong>
                <span>
                  {areas.length === 0
                    ? `No active dining areas for ${outlet?.name ?? restaurant}. Add an area and table in Setup.`
                    : `No active tables for ${outlet?.name ?? restaurant}. Add or activate one in Setup.`}
                </span>
              </div>
            ) : (
              <>
                <div className="chips" role="group" aria-label="Areas">
                  <button
                    className={area === "all" ? "on" : ""}
                    onClick={() => {
                      setArea("all");
                      setTablePage(0);
                    }}
                  >
                    All
                  </button>
                  {areas.map((a) => (
                    <button
                      key={a.id}
                      className={area === a.id ? "on" : ""}
                      onClick={() => {
                        setArea(a.id);
                        setTablePage(0);
                      }}
                    >
                      {a.name}
                    </button>
                  ))}
                </div>
                {shown.length === 0 ? (
                  <p className="pos-dashboard-empty">
                    No active tables in this area.
                  </p>
                ) : (
                  <>
                    <div className="table-grid">
                      {visibleTables.map((t) => (
                        <button
                          key={t.id}
                          aria-label={`Table ${t.name}, ${STATUS[t.status]}, ${t.capacity} seats`}
                          className={"table-card " + t.status.toLowerCase()}
                          onClick={() =>
                            t.orderId
                              ? setOpen(t.orderId)
                              : start({ orderType: "DINE_IN", tableId: t.id })
                          }
                        >
                          <strong>{t.name}</strong>
                          <span>{STATUS[t.status]}</span>
                          <small>{t.capacity} seats</small>
                        </button>
                      ))}
                    </div>
                    {tablePageCount > 1 && (
                      <nav
                        className="pos-dashboard-pagination"
                        aria-label="Table pages"
                      >
                        <button
                          type="button"
                          aria-label="Previous tables"
                          disabled={currentTablePage === 0}
                          onClick={() => setTablePage(currentTablePage - 1)}
                        >
                          ‹ Previous
                        </button>
                        <span aria-live="polite">
                          {tablePageStart + 1}–
                          {Math.min(
                            tablePageStart + TABLES_PER_PAGE,
                            shown.length,
                          )}{" "}
                          of {shown.length}
                        </span>
                        <button
                          type="button"
                          aria-label="Next tables"
                          disabled={currentTablePage >= tablePageCount - 1}
                          onClick={() =>
                            setTablePage(
                              Math.min(tablePageCount - 1, currentTablePage + 1),
                            )
                          }
                        >
                          Next ›
                        </button>
                      </nav>
                    )}
                  </>
                )}
              </>
            )}
          </section>
</Tile>
<Tile id="top" title="Top items today">
          {canViewSales && (
            <section
              className="pos-dashboard-card pos-dashboard-top-items"
              aria-label="Top items today"
            >
              <div className="pos-dashboard-section-head">
                <div>
                  <h3>Top items today</h3>
                  <p>Ranked by sales amount</p>
                </div>
                <span className="pos-dashboard-rank-icon" aria-hidden="true">
                  ★
                </span>
              </div>
              {dailySalesLoading && !dailySales ? (
                <p role="status" className="muted">
                  Loading sales insights…
                </p>
              ) : dailySalesError ? (
                <p className="muted">Sales insights could not be loaded.</p>
              ) : dailySales?.topItems.length ? (
                <>
                  <ol>
                    {visibleTopItems.map((item, index) => (
                      <li key={`${item.name}-${index}`}>
                        <span className="pos-dashboard-rank">
                          {topItemsStart + index + 1}
                        </span>
                        <span className="pos-dashboard-item-name">
                          <strong>{item.name}</strong>
                          <small>{item.quantity} sold</small>
                        </span>
                        <strong className="pos-dashboard-item-amount">
                          {rupees(item.amount)}
                        </strong>
                      </li>
                    ))}
                  </ol>
                  {topItemsPageCount > 1 && (
                    <nav
                      className="pos-dashboard-pagination"
                      aria-label="Top items pages"
                    >
                      <button
                        type="button"
                        aria-label="Previous top items"
                        disabled={currentTopItemsPage === 0}
                        onClick={() =>
                          setTopItemsPage((page) => Math.max(0, page - 1))
                        }
                      >
                        ‹ Previous
                      </button>
                      <span aria-live="polite">
                        {topItemsStart + 1}–
                        {Math.min(
                          topItemsStart + TOP_ITEMS_PER_PAGE,
                          topItems.length,
                        )}{" "}
                        of {topItems.length}
                      </span>
                      <button
                        type="button"
                        aria-label="Next top items"
                        disabled={currentTopItemsPage >= topItemsPageCount - 1}
                        onClick={() =>
                          setTopItemsPage((page) =>
                            Math.min(topItemsPageCount - 1, page + 1),
                          )
                        }
                      >
                        Next ›
                      </button>
                    </nav>
                  )}
                </>
              ) : (
                <p className="pos-dashboard-empty">
                  No item sales recorded today. Top items will appear after
                  bills include menu items.
                </p>
              )}
            </section>
          )}
</Tile>
<Tile id="attention" title="Needs attention" wide>
            <section
              className="pos-dashboard-card pos-dashboard-attention"
              aria-label="Needs attention"
            >
              <AttentionOrders orders={orders} onChanged={() => { if (outlet) void refresh(outlet) }} />
              <div className="pos-dashboard-section-head">
                <div>
                  <h3>Needs attention</h3>
                  <p>Oldest open orders and kitchen tickets requiring action</p>
                </div>
                <span className="pos-dashboard-orders-count">
                  {openOrdersNeedingAttention.length + kitchenAlerts.length}{" "}
                  items
                </span>
              </div>
              <div className="pos-dashboard-attention-grid">
                <section
                  className="pos-dashboard-attention-column"
                  aria-label="Oldest open orders"
                >
                  <h4>Oldest open orders</h4>
                  {openOrdersNeedingAttention.length ? (
                    <ol className="pos-dashboard-attention-list">
                      {openOrdersNeedingAttention.map((order) => (
                        <li key={order.id}>
                          <button
                            type="button"
                            className="pos-dashboard-attention-order"
                            onClick={() => setOpen(order.id)}
                            aria-label={`Order ${order.deviceOrderNo ? orderLabel(order) : order.orderNo}, ${orderLocation(order)}, opened ${elapsedTime(order.createdAt)} ago`}
                          >
                            <span className="pos-dashboard-attention-main">
                              <strong>
                                Order {orderLabel(order)} · {orderLocation(order)}
                              </strong>
                              <small>{order.itemCount} items · Open</small>
                            </span>
                            <span className="pos-dashboard-attention-age">
                              {elapsedTime(order.createdAt)}
                            </span>
                          </button>
                        </li>
                      ))}
                    </ol>
                  ) : (
                    <p className="pos-dashboard-empty">
                      No open orders to monitor right now.
                    </p>
                  )}
                </section>
                <section
                  className="pos-dashboard-attention-column"
                  aria-label="Kitchen tickets needing attention"
                >
                  <h4>Kitchen tickets</h4>
                  {kitchenError && !kitchenBoard ? (
                    <p role="alert" className="pos-dashboard-empty">
                      Kitchen board unavailable: {kitchenError}
                    </p>
                  ) : kitchenLoading && !kitchenBoard ? (
                    <p role="status" className="pos-dashboard-empty">
                      Loading kitchen tickets…
                    </p>
                  ) : kitchenAlerts.length ? (
                    <ol className="pos-dashboard-attention-list">
                      {kitchenAlerts.map(({ station, card, label }) => (
                        <li key={card.kotId}>
                          <button
                            type="button"
                            className="pos-dashboard-attention-ticket"
                            onClick={() => setOpen(card.orderId)}
                            aria-label={`KOT ${card.kotNo}, ${label}, order ${card.orderNo}, ${card.ageMinutes} minutes`}
                          >
                            <span className="pos-dashboard-attention-main">
                              <strong>
                                KOT #{card.kotNo} · Order #{card.orderNo}
                              </strong>
                              <small>
                                {station} · {orderLocation(card)}
                              </small>
                            </span>
                            <span
                              className={
                                "pos-dashboard-attention-status " +
                                (card.level === "LATE"
                                  ? "late"
                                  : label === "Ready to serve"
                                    ? "ready"
                                    : "warn")
                              }
                            >
                              {label} · {card.ageMinutes}m
                            </span>
                          </button>
                        </li>
                      ))}
                    </ol>
                  ) : (
                    <p className="pos-dashboard-empty">
                      {kitchenBoard?.stations.some(
                        (station) => station.cards.length > 0,
                      )
                        ? "Kitchen tickets are on track."
                        : "No active kitchen tickets right now."}
                    </p>
                  )}
                  {kitchenError && kitchenBoard && (
                    <small className="pos-dashboard-stale">
                      Refresh failed; showing the last kitchen update.
                    </small>
                  )}
                </section>
              </div>
            </section>
</Tile>
<Tile id="channels" title="Order channel mix">
              {canViewSales && (
                <section
                  className="pos-dashboard-card"
                  aria-label="Order channel mix"
                >
                  <div className="pos-dashboard-section-head">
                    <div>
                      <h3>Order-channel mix</h3>
                      <p>Today’s bill counts and sales by type</p>
                    </div>
                  </div>
                  {dailySalesLoading && !dailySales ? (
                    <p role="status" className="pos-dashboard-empty">
                      Loading channel totals…
                    </p>
                  ) : dailySalesError && !dailySales ? (
                    <p className="pos-dashboard-empty">
                      Channel totals are unavailable.
                    </p>
                  ) : (
                    <ul className="pos-dashboard-channel-list">
                      {channels.map((channel) => (
                        <li key={channel.type}>
                          <strong>{channel.label}</strong>
                          <span>
                            {channel.bills}{" "}
                            {channel.bills === 1 ? "bill" : "bills"}
                          </span>
                          <strong>{rupees(channel.amount)}</strong>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>
              )}
</Tile>
<Tile id="hourly" title="Hourly sales trend" wide>
              {canViewSales && (
                <section
                  className="pos-dashboard-card"
                  aria-label="Hourly sales trend"
                >
                  <div className="pos-dashboard-section-head">
                    <div>
                      <h3>Hourly sales</h3>
                      <p>Sales amount by hour today</p>
                    </div>
                  </div>
                  {hourlySalesLoading && hourlySales.length === 0 ? (
                    <p role="status" className="pos-dashboard-empty">
                      Loading hourly sales…
                    </p>
                  ) : hourlySalesError && hourlySales.length === 0 ? (
                    <p className="pos-dashboard-empty">
                      Hourly sales are unavailable.
                    </p>
                  ) : hourlySales.length === 0 ? (
                    <p className="pos-dashboard-empty">
                      No billed sales recorded today yet.
                    </p>
                  ) : (
                    <>
                      {hourlyPeak > 0 && (
                        <p className="pos-dashboard-hourly-summary">
                          Peak: {hourLabel(peakSalesHour.hour)} ·{" "}
                          {rupees(peakSalesHour.amount)}
                        </p>
                      )}
                      <div
                        className="pos-dashboard-hourly-chart"
                        role="img"
                        aria-label={`Hourly sales chart, peak sales ${rupees(peakSalesHour.amount)}`}
                      >
                        <div className="pos-dashboard-hourly-bars">
                          {hourlyBars.map((row) => (
                            <span
                              key={row.hour}
                              title={`${hourLabel(row.hour)} · ${rupees(row.amount)} · ${row.bills} bills`}
                              style={{
                                height: hourlyPeak
                                  ? `${(row.value / hourlyPeak) * 100}%`
                                  : "0%",
                              }}
                            />
                          ))}
                        </div>
                        <div
                          className="pos-dashboard-hourly-axis"
                          aria-hidden="true"
                        >
                          <span>12am</span>
                          <span>6am</span>
                          <span>12pm</span>
                          <span>6pm</span>
                          <span>12am</span>
                        </div>
                      </div>
                    </>
                  )}
                  {hourlySalesError && hourlySales.length > 0 && (
                    <small className="pos-dashboard-stale">
                      Refresh failed; showing the last hourly report.
                    </small>
                  )}
                </section>
              )}
</Tile>
<Tile id="loose" title="Takeaway & delivery">
          <section
            className="pos-dashboard-card pos-dashboard-loose-orders"
            aria-label="Takeaway and delivery orders"
          >
            <div className="pos-dashboard-section-head">
              <div>
                <h3>Takeaway &amp; delivery</h3>
                <p>
                  {looseOpenOrders} open · {looseBillPendingOrders} bill pending
                </p>
              </div>
              <div className="pos-dashboard-orders-tools">
                <span className="pos-dashboard-order-refresh">
                  <i /> Live · 15s
                </span>
                <span className="pos-dashboard-orders-count">
                  {loose.length} {loose.length === 1 ? "order" : "orders"}
                </span>
              </div>
            </div>
            {loose.length === 0 ? (
              <p className="pos-dashboard-orders-empty">
                No active takeaway or delivery orders. New orders will appear
                here as soon as they are created.
              </p>
            ) : (
              <>
                <ul>
                  {visibleLooseOrders.map((o) => (
                    <li key={o.id}>
                      <button
                        className="pos-dashboard-order"
                        onClick={() => setOpen(o.id)}
                      >
                        <span
                          className={
                            "pos-dashboard-order-type " +
                            (o.orderType === "TAKEAWAY"
                              ? "takeaway"
                              : "delivery")
                          }
                          aria-hidden="true"
                        >
                          {o.orderType === "TAKEAWAY" ? "T" : "D"}
                        </span>
                        <span className="pos-dashboard-order-main">
                          <span className="pos-dashboard-order-topline">
                            <strong>
                              {orderLabel(o)} ·{" "}
                              {o.orderType === "TAKEAWAY"
                                ? "Takeaway"
                                : "Delivery"}
                            </strong>
                            <span
                              className={
                                "pos-dashboard-order-status " +
                                (o.status === "BILLED"
                                  ? "bill-pending"
                                  : "running")
                              }
                            >
                              {o.status === "BILLED"
                                ? "Bill pending"
                                : "Running"}
                            </span>
                          </span>
                          <small>
                            {o.itemCount} item{o.itemCount === 1 ? "" : "s"}
                          </small>
                        </span>
                        <span className="pos-dashboard-order-total">
                          <strong>{rupees(o.subtotal)}</strong>
                          <small>Subtotal</small>
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>
                {orderPageCount > 1 && (
                  <nav
                    className="pos-dashboard-pagination"
                    aria-label="Takeaway and delivery order pages"
                  >
                    <button
                      type="button"
                      aria-label="Previous orders"
                      disabled={currentOrderPage === 0}
                      onClick={() =>
                        setOrderPage((page) => Math.max(0, page - 1))
                      }
                    >
                      ‹ Previous
                    </button>
                    <span aria-live="polite">
                      {currentOrderPage * ORDERS_PER_PAGE + 1}–
                      {Math.min(
                        (currentOrderPage + 1) * ORDERS_PER_PAGE,
                        loose.length,
                      )}{" "}
                      of {loose.length}
                    </span>
                    <button
                      type="button"
                      aria-label="Next orders"
                      disabled={currentOrderPage >= orderPageCount - 1}
                      onClick={() =>
                        setOrderPage((page) =>
                          Math.min(orderPageCount - 1, page + 1),
                        )
                      }
                    >
                      Next ›
                    </button>
                  </nav>
                )}
              </>
            )}
          </section>
</Tile>
      </TileBoard>
    </section>
  );
}
