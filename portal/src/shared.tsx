import { DependencyList, useEffect, useRef, useState } from "react";
import type { AccessEvent, Card, Page } from "./api";

const timeFormat = new Intl.DateTimeFormat("vi-VN", {
  timeZone: "Asia/Ho_Chi_Minh",
  day: "2-digit",
  month: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
});
export const formatTime = (value: string) => timeFormat.format(new Date(value));

const reasons: Record<string, string> = {
  GRANTED: "Hợp lệ",
  UNKNOWN_CARD: "Thẻ chưa đăng ký",
  CARD_LOCKED: "Thẻ đang bị khóa",
  CHALLENGE_EXPIRED: "Quá thời gian xác thực",
  SIGNATURE_INVALID: "Chữ ký không đúng",
  CHALLENGE_MISMATCH: "Dữ liệu xác thực không khớp",
  PIN_INVALID: "Sai mã PIN",
  PIN_BLOCKED: "Khóa PIN do sai quá số lần",
  NETWORK_OFFLINE: "Cổng mất mạng",
  CARD_REMOVED: "Rút thẻ giữa chừng",
  MANUAL_OPEN: "Ban quản lý mở cửa",
};
export const reasonText = (code: string) => reasons[code] ?? code;
export const directionText = (direction: AccessEvent["direction"]) =>
  direction === "IN" ? "Vào" : direction === "OUT" ? "Ra" : "Tại quầy";
/** Mã cư dân: số phòng và số thứ tự trong hộ. */
export const residentCode = (item: { room: string | null; memberNo: number | null }) =>
  item.room ? `${item.room}-${String(item.memberNo).padStart(2, "0")}` : "";
export const household = (card: Card) =>
  card.room ? `Phòng ${card.room} · ${card.householdHead ? "Chủ hộ" : "Thành viên"}` : "Chưa gắn phòng";

/** Tải dữ liệu theo deps, có thể tự lặp lại. Phản hồi cũ về muộn bị bỏ qua. */
export function useLoad<T>(load: () => Promise<T>, deps: DependencyList, everyMs?: number) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(true);
  const [tick, setTick] = useState(0);
  const sequence = useRef(0);

  const run = (showBusy: boolean) => {
    const current = ++sequence.current;
    if (showBusy) setBusy(true);
    load().then(
      value => {
        if (current !== sequence.current) return;
        setData(value);
        setError("");
        setBusy(false);
      },
      (cause: Error) => {
        if (current !== sequence.current) return;
        setError(cause.message);
        setBusy(false);
      },
    );
  };

  useEffect(() => {
    run(true);
    const timer = everyMs ? window.setInterval(() => run(false), everyMs) : undefined;
    return () => {
      sequence.current++;
      window.clearInterval(timer);
    };
  }, [...deps, tick]);

  return { data, error, busy, reload: () => setTick(value => value + 1) };
}

export function Status({ card }: { card: Card }) {
  return (
    <span className="badges">
      <span className={card.status === "ACTIVE" ? "badge good" : "badge bad"}>
        {card.status === "ACTIVE" ? "Hoạt động" : card.status === "LOCKED" ? "Đã khóa" : "Đã hủy"}
      </span>
      {card.pinBlocked && <span className="badge warn">Khóa PIN</span>}
    </span>
  );
}

export function EventList({ events, onCard }: { events: AccessEvent[]; onCard?: (cardId: string) => void }) {
  const [open, setOpen] = useState("");
  return (
    <ul className="rows">
      {events.map(event => (
        <li key={event.eventId}>
          <button className="row event-row" aria-expanded={open === event.eventId}
            onClick={() => setOpen(open === event.eventId ? "" : event.eventId)}>
            <span className={event.result === "ALLOW" ? "dot good" : "dot bad"} aria-hidden="true" />
            <span className="who">
              <strong>{event.residentName ?? event.cardId}</strong>
              <small>{event.room ? `Mã cư dân ${residentCode(event)}` : "Chưa gắn phòng"}</small>
            </span>
            <span className="what">
              <span className={event.result === "ALLOW" ? "good-text" : "bad-text"}>
                {event.result === "ALLOW" ? "Được " : "Từ chối · "}
                {event.result === "ALLOW" ? directionText(event.direction).toLowerCase() : reasonText(event.reasonCode)}
              </span>
              <small>{directionText(event.direction)} · {event.gateId}</small>
            </span>
            <time>{formatTime(event.occurredAt)}</time>
          </button>
          {open === event.eventId && (
            <dl className="details">
              <dt>Mã thẻ</dt>
              <dd>
                {event.cardId}
                {onCard && <button className="link" onClick={() => onCard(event.cardId)}>Mở thẻ</button>}
              </dd>
              <dt>Mã lượt</dt><dd className="mono">{event.eventId}</dd>
              <dt>Máy chủ nhận</dt><dd>{formatTime(event.receivedAt)}</dd>
              <dt>Nguồn</dt><dd>{event.source === "SERVER" ? "Máy chủ xét" : event.source === "GATE" ? "Cổng gửi lên" : "Ban quản lý mở"}</dd>
            </dl>
          )}
        </li>
      ))}
    </ul>
  );
}

export function ListState({ busy, error, page, empty }: {
  busy: boolean; error: string; page: Page<unknown> | null; empty: string;
}) {
  if (error) return <p className="state bad-text" role="alert">{error}</p>;
  if (busy && !page) return <p className="state">Đang tải…</p>;
  if (page && page.items.length === 0) return <p className="state">{empty}</p>;
  return null;
}

export function Pager({ page, onPage }: { page: Page<unknown> | null; onPage: (next: number) => void }) {
  if (!page || page.total <= page.size) return null;
  const last = Math.ceil(page.total / page.size);
  return (
    <div className="pager">
      <button disabled={page.page <= 1} onClick={() => onPage(page.page - 1)}>Trang trước</button>
      <span>Trang {page.page} / {last}</span>
      <button disabled={page.page >= last} onClick={() => onPage(page.page + 1)}>Trang sau</button>
    </div>
  );
}
