import { useEffect, useState } from "react";
import type { AccessEvent, Api, Card, Page, Unblock } from "./api";
import { EventList, formatTime, household, ListState, Pager, residentCode, Status, useLoad } from "./shared";

const filters = [
  { id: "", label: "Tất cả", query: "" },
  { id: "pin", label: "Khóa PIN", query: "&pinBlocked=true" },
  { id: "locked", label: "Đã khóa", query: "&status=LOCKED" },
];

export function Cards({ api, selected, onSelect }: {
  api: Api; selected: string; onSelect: (cardId: string) => void;
}) {
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState("");
  const [floor, setFloor] = useState("");
  const [room, setRoom] = useState("");
  const [page, setPage] = useState(1);
  const query = filters.find(item => item.id === filter)!.query;
  const place = (/^[1-9][0-9]?$/.test(floor) ? `&floor=${floor}` : "") + (/^[0-9]{3,4}$/.test(room) ? `&room=${room}` : "");
  const { data, error, busy, reload } = useLoad(
    () => api<Page<Card>>(`/cards?size=20&page=${page}&q=${encodeURIComponent(search)}${query}${place}`),
    [search, filter, place, page],
  );

  return (
    <>
      <header className="page-head">
        <h1>Thẻ</h1>
        <p>{data ? `${data.total} thẻ` : ""}</p>
      </header>
      <div className="toolbar">
        <input type="search" aria-label="Tìm theo tên hoặc mã thẻ" placeholder="Tìm theo tên hoặc mã thẻ" maxLength={96}
          value={search} onChange={event => { setSearch(event.target.value); setPage(1); }} />
        <input aria-label="Tầng" placeholder="Tầng" inputMode="numeric" size={5} maxLength={2}
          value={floor} onChange={event => { setFloor(event.target.value.trim()); setPage(1); }} />
        <input aria-label="Số phòng" placeholder="Phòng, ví dụ 1204" inputMode="numeric" size={16} maxLength={4}
          value={room} onChange={event => { setRoom(event.target.value.trim()); setPage(1); }} />
        <div className="chips">
          {filters.map(item => (
            <button key={item.id} className={filter === item.id ? "chip active" : "chip"}
              onClick={() => { setFilter(item.id); setPage(1); }}>{item.label}</button>
          ))}
        </div>
      </div>
      <section className="panel">
        <ListState busy={busy} error={error} page={data} empty="Không có thẻ phù hợp." />
        <ul className="rows">
          {data?.items.map(card => (
            <li key={card.cardId}>
              <button className="row" onClick={() => onSelect(card.cardId)}>
                <span className="who">
                  <strong>{card.residentName ?? card.cardId}</strong>
                  <small>{card.residentName ? `${card.cardId} · ` : ""}{household(card)}</small>
                </span>
                <Status card={card} />
              </button>
            </li>
          ))}
        </ul>
        <Pager page={data} onPage={setPage} />
      </section>
      {selected && <CardDrawer key={selected} api={api} cardId={selected} onChanged={reload} onClose={() => onSelect("")} />}
    </>
  );
}

function CardDrawer({ api, cardId, onChanged, onClose }: {
  api: Api; cardId: string; onChanged: () => void; onClose: () => void;
}) {
  const path = `/cards/${encodeURIComponent(cardId)}`;
  const { data, error } = useLoad(async () => {
    const [cards, requests, events] = await Promise.all([
      api<Page<Card>>(`/cards?size=1&cardId=${encodeURIComponent(cardId)}`),
      api<Page<Unblock>>(`${path}/pin-unblock-requests?size=5`).catch(() => null),
      api<Page<AccessEvent>>(`/access/events?size=5&cardId=${encodeURIComponent(cardId)}`),
    ]);
    return { card: cards.items[0], requests, events };
  }, [cardId], 4000);
  const [gate, setGate] = useState("GATE-01");
  const [confirmLock, setConfirmLock] = useState(false);
  const [actionError, setActionError] = useState("");
  const [working, setWorking] = useState(false);
  const [override, setOverride] = useState<Card | null>(null);
  const card = override ?? data?.card;
  const pending = data?.requests?.items.find(item => item.status === "PENDING");

  useEffect(() => setOverride(null), [data]);
  useEffect(() => {
    const close = (event: KeyboardEvent) => event.key === "Escape" && onClose();
    window.addEventListener("keydown", close);
    return () => window.removeEventListener("keydown", close);
  }, [onClose]);

  async function act(action: () => Promise<unknown>) {
    setWorking(true);
    setActionError("");
    try {
      await action();
      onChanged();
    } catch (cause) {
      setActionError((cause as Error).message);
    } finally {
      setWorking(false);
      setConfirmLock(false);
    }
  }

  const setStatus = (status: Card["status"]) =>
    act(async () => setOverride(await api<Card>(`${path}/status`, { method: "PATCH", body: { status } })));

  return (
    <div className="overlay" onClick={onClose}>
      <aside className="drawer" role="dialog" aria-modal="true" aria-label="Chi tiết thẻ" onClick={event => event.stopPropagation()}>
        <button className="link close" onClick={onClose}>Đóng</button>
        {!card ? <p className="state">{error || (data ? "Không tìm thấy thẻ." : "Đang tải…")}</p> : (
          <>
            <h2>{card.residentName ?? card.cardId}</h2>
            <p className="muted">
              {card.residentName && `${card.cardId} · `}{household(card)}{card.room && ` · Mã cư dân ${residentCode(card)}`} · cấp {formatTime(card.issuedAt)}
            </p>
            <Status card={card} />

            <div className="actions">
              {card.status === "CANCELLED" ? <p className="muted">Thẻ đã hủy vĩnh viễn.</p> : card.status === "LOCKED" ? (
                <button className="primary" disabled={working} onClick={() => void setStatus("ACTIVE")}>Mở khóa thẻ</button>
              ) : confirmLock ? (
                <>
                  <button className="danger" disabled={working} onClick={() => void setStatus("LOCKED")}>Xác nhận khóa thẻ</button>
                  <button onClick={() => setConfirmLock(false)}>Hủy</button>
                </>
              ) : (
                <button onClick={() => setConfirmLock(true)}>Khóa thẻ</button>
              )}
            </div>

            {(card.pinBlocked || data?.requests?.items.length) ? (
              <section>
                <h3>Mở khóa PIN</h3>
                {pending ? (
                  <p className="notice">Đang chờ thẻ tại {pending.targetGateId}. Cư dân cắm thẻ ở cổng này để hoàn tất.</p>
                ) : card.pinBlocked && (
                  <div className="actions">
                    <select aria-label="Cổng thực hiện" value={gate} onChange={event => setGate(event.target.value)}>
                      <option>GATE-01</option>
                      <option>GATE-02</option>
                    </select>
                    <button className="primary" disabled={working} onClick={() => void act(() =>
                      api(`${path}/pin-unblock-requests`, { method: "POST", body: { targetGateId: gate } }))}>
                      Gửi yêu cầu mở khóa
                    </button>
                  </div>
                )}
                <ul className="history">
                  {data?.requests?.items.map(item => (
                    <li key={item.requestId}>
                      <span>{formatTime(item.requestedAt)} · {item.targetGateId}</span>
                      <span>{item.status === "PENDING" ? "Đang chờ" : item.status === "SUCCEEDED" ? "Đã mở trên thẻ" : "Thất bại"}</span>
                    </li>
                  ))}
                </ul>
              </section>
            ) : null}
            {actionError && <p className="bad-text" role="alert">{actionError}</p>}

            <h3>Lượt gần đây</h3>
            {data && data.events.items.length === 0 && <p className="muted">Chưa có lượt nào.</p>}
            {data && <EventList events={data.events.items} />}
          </>
        )}
      </aside>
    </div>
  );
}
