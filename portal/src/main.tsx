import { FormEvent, useState } from "react";
import { createRoot } from "react-dom/client";
import "./style.css";

type Session = { accessToken: string; expiresAt: string };
type Event = {
  eventId: string;
  cardId: string;
  gateId: string;
  direction: "IN" | "OUT" | null;
  occurredAt: string;
  result: "ALLOW" | "DENY";
  reasonCode: string;
};
type EventPage = { items: Event[]; page: number; size: number; total: number };
type Card = { cardId: string; status: "ACTIVE" | "LOCKED"; issuedAt: string; pinBlocked: boolean };
type CardPage = { items: Card[]; page: number; size: number; total: number };
type Filters = { cardId: string; direction: string; result: string; from: string; to: string };
type CardFilters = { cardId: string; status: string };

const emptyFilters: Filters = { cardId: "", direction: "", result: "", from: "", to: "" };
const emptyCardFilters: CardFilters = { cardId: "", status: "" };
const dateFormat = new Intl.DateTimeFormat("vi-VN", {
  timeZone: "Asia/Ho_Chi_Minh",
  dateStyle: "short",
  timeStyle: "medium",
});
const vietnamTime = (value: string) => new Date(`${value}:00+07:00`);

async function api<T>(path: string, token?: string, body?: object): Promise<T> {
  const response = await fetch(`/api/v1${path}`, {
    method: body ? "POST" : "GET",
    headers: {
      ...(body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!response.ok) {
    const error = await response.json().catch(() => null);
    throw new Error(error?.message || `Yêu cầu thất bại (HTTP ${response.status}).`);
  }
  return response.json() as Promise<T>;
}

function App() {
  const [session, setSession] = useState<Session | null>(null);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [draft, setDraft] = useState<Filters>(emptyFilters);
  const [filters, setFilters] = useState<Filters>(emptyFilters);
  const [events, setEvents] = useState<EventPage | null>(null);
  const [page, setPage] = useState(1);
  const [view, setView] = useState<"events" | "cards">("events");
  const [cardDraft, setCardDraft] = useState<CardFilters>(emptyCardFilters);
  const [cardFilters, setCardFilters] = useState<CardFilters>(emptyCardFilters);
  const [cards, setCards] = useState<CardPage | null>(null);
  const [cardPage, setCardPage] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function loadEvents(token: string, selected: Filters, nextPage: number) {
    setBusy(true);
    setError("");
    try {
      const query = new URLSearchParams({ page: String(nextPage), size: "20" });
      if (selected.cardId.trim()) query.set("cardId", selected.cardId.trim());
      if (selected.direction) query.set("direction", selected.direction);
      if (selected.result) query.set("result", selected.result);
      if (selected.from) query.set("from", vietnamTime(selected.from).toISOString());
      if (selected.to) query.set("to", vietnamTime(selected.to).toISOString());
      const data = await api<EventPage>(`/access/events?${query}`, token);
      setEvents(data);
      setPage(nextPage);
      setFilters(selected);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Không tải được nhật ký.");
      setEvents(null);
      if (cause instanceof Error && /xác thực|HTTP 401/i.test(cause.message)) setSession(null);
    } finally {
      setBusy(false);
    }
  }

  async function loadCards(token: string, selected: CardFilters, nextPage: number) {
    setBusy(true);
    setError("");
    try {
      const query = new URLSearchParams({ page: String(nextPage), size: "20" });
      if (selected.cardId.trim()) query.set("cardId", selected.cardId.trim());
      if (selected.status) query.set("status", selected.status);
      const data = await api<CardPage>(`/cards?${query}`, token);
      setCards(data);
      setCardPage(nextPage);
      setCardFilters(selected);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Không tải được danh sách thẻ.");
      setCards(null);
      if (cause instanceof Error && /xác thực|HTTP 401/i.test(cause.message)) setSession(null);
    } finally {
      setBusy(false);
    }
  }

  async function login(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError("");
    try {
      const next = await api<Session>("/auth/login", undefined, { username, password });
      setSession(next);
      setPassword("");
      await loadEvents(next.accessToken, emptyFilters, 1);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Không đăng nhập được.");
      setBusy(false);
    }
  }

  function search(event: FormEvent) {
    event.preventDefault();
    if (!session) return;
    if (draft.from && draft.to && vietnamTime(draft.from) >= vietnamTime(draft.to)) {
      setError("Thời điểm kết thúc phải sau thời điểm bắt đầu.");
      return;
    }
    void loadEvents(session.accessToken, draft, 1);
  }

  function searchCards(event: FormEvent) {
    event.preventDefault();
    if (session) void loadCards(session.accessToken, cardDraft, 1);
  }

  function selectView(next: "events" | "cards") {
    setView(next);
    setError("");
    if (next === "cards" && session && !cards) void loadCards(session.accessToken, emptyCardFilters, 1);
  }

  return (
    <main className="shell">
      <header className="topbar">
        <div>
          <p className="eyebrow">QUẢN TRỊ RA VÀO</p>
          <h1>Nhật ký chung cư</h1>
        </div>
        {session && <button className="text-button" onClick={() => { setSession(null); setEvents(null); }}>Đăng xuất</button>}
      </header>

      {!session ? (
        <section className="login-card">
          <h2>Đăng nhập</h2>
          <p>Truy cập nhật ký bằng tài khoản quản trị.</p>
          <form onSubmit={login}>
            <label>Tên đăng nhập<input autoComplete="username" required value={username} onChange={event => setUsername(event.target.value)} /></label>
            <label>Mật khẩu<input type="password" autoComplete="current-password" required value={password} onChange={event => setPassword(event.target.value)} /></label>
            <button disabled={busy} type="submit">{busy ? "Đang đăng nhập…" : "Đăng nhập"}</button>
          </form>
        </section>
      ) : (
        <>
          <nav className="tabs" aria-label="Mục quản trị">
            <button className={view === "events" ? "active" : ""} onClick={() => selectView("events")}>Nhật ký</button>
            <button className={view === "cards" ? "active" : ""} onClick={() => selectView("cards")}>Danh sách thẻ</button>
          </nav>
          {view === "events" ? <>
          <section className="intro">
            <div><h2>Lượt ra vào</h2><p>Thời gian hiển thị theo giờ Việt Nam.</p></div>
            <button className="secondary" disabled={busy} onClick={() => void loadEvents(session.accessToken, filters, page)}>Làm mới</button>
          </section>
          <form className="filters" onSubmit={search}>
            <label>Mã thẻ<input placeholder="Ví dụ SIM-…" pattern="[A-Za-z0-9_-]{1,32}" value={draft.cardId} onChange={event => setDraft({ ...draft, cardId: event.target.value })} /></label>
            <label>Chiều<select value={draft.direction} onChange={event => setDraft({ ...draft, direction: event.target.value })}><option value="">Tất cả</option><option value="IN">Vào</option><option value="OUT">Ra</option></select></label>
            <label>Kết quả<select value={draft.result} onChange={event => setDraft({ ...draft, result: event.target.value })}><option value="">Tất cả</option><option value="ALLOW">Cho phép</option><option value="DENY">Từ chối</option></select></label>
            <label>Từ lúc<input type="datetime-local" value={draft.from} onChange={event => setDraft({ ...draft, from: event.target.value })} /></label>
            <label>Đến trước<input type="datetime-local" value={draft.to} onChange={event => setDraft({ ...draft, to: event.target.value })} /></label>
            <button disabled={busy} type="submit">Tra cứu</button>
          </form>
          <section className="results">
            <div className="results-head"><h3>Danh sách sự kiện</h3><span>{events?.total ?? 0} lượt</span></div>
            <div className="table-scroll">
              <table>
                <thead><tr><th>Thời gian</th><th>Mã thẻ</th><th>Cổng</th><th>Chiều</th><th>Kết quả</th><th>Lý do</th><th>Mã lượt</th></tr></thead>
                <tbody>
                  {events?.items.map(item => <tr key={item.eventId}>
                    <td>{dateFormat.format(new Date(item.occurredAt))}</td>
                    <td className="strong">{item.cardId}</td><td>{item.gateId}</td>
                    <td>{item.direction === "IN" ? "Vào" : item.direction === "OUT" ? "Ra" : "Tại trạm"}</td>
                    <td><span className={item.result === "ALLOW" ? "badge allowed" : "badge denied"}>{item.result === "ALLOW" ? "Cho phép" : "Từ chối"}</span></td>
                    <td>{item.reasonCode}</td><td className="event-id">{item.eventId}</td>
                  </tr>)}
                </tbody>
              </table>
              {!busy && events?.items.length === 0 && <p className="empty">Không có sự kiện phù hợp.</p>}
              {busy && <p className="empty">Đang tải nhật ký…</p>}
            </div>
            {events && events.total > events.size && <div className="pagination">
              <button className="secondary" disabled={busy || page === 1} onClick={() => void loadEvents(session.accessToken, filters, page - 1)}>Trang trước</button>
              <span>Trang {page} / {Math.ceil(events.total / events.size)}</span>
              <button className="secondary" disabled={busy || page * events.size >= events.total} onClick={() => void loadEvents(session.accessToken, filters, page + 1)}>Trang sau</button>
            </div>}
          </section>
          </> : <>
          <section className="intro">
            <div><h2>Danh sách thẻ</h2><p>Trạng thái quản trị của thẻ và trạng thái khóa PIN do trạm báo về.</p></div>
            <button className="secondary" disabled={busy} onClick={() => void loadCards(session.accessToken, cardFilters, cardPage)}>Làm mới</button>
          </section>
          <form className="filters card-filters" onSubmit={searchCards}>
            <label>Mã thẻ<input placeholder="Nhập mã thẻ" pattern="[A-Za-z0-9_-]{1,32}" value={cardDraft.cardId} onChange={event => setCardDraft({ ...cardDraft, cardId: event.target.value })} /></label>
            <label>Trạng thái<select value={cardDraft.status} onChange={event => setCardDraft({ ...cardDraft, status: event.target.value })}><option value="">Tất cả</option><option value="ACTIVE">Hoạt động</option><option value="LOCKED">Đã khóa</option></select></label>
            <button disabled={busy} type="submit">Tra cứu</button>
          </form>
          <section className="results">
            <div className="results-head"><h3>Thẻ đã cấp</h3><span>{cards?.total ?? 0} thẻ</span></div>
            <div className="table-scroll"><table>
              <thead><tr><th>Mã thẻ</th><th>Trạng thái</th><th>Ngày cấp</th></tr></thead>
              <tbody>{cards?.items.map(card => <tr key={card.cardId}>
                <td className="strong">{card.cardId}</td>
                <td>
                  <span className={card.status === "ACTIVE" ? "badge allowed" : "badge denied"}>{card.status === "ACTIVE" ? "Hoạt động" : "Đã khóa"}</span>
                  {card.pinBlocked && <> <span className="badge denied" title="Nhập sai PIN quá số lần, cần mở khóa PIN từ xa">Khóa PIN</span></>}
                </td>
                <td>{dateFormat.format(new Date(card.issuedAt))}</td>
              </tr>)}</tbody>
            </table>
            {!busy && cards?.items.length === 0 && <p className="empty">Không có thẻ phù hợp.</p>}
            {busy && <p className="empty">Đang tải danh sách thẻ…</p>}</div>
            {cards && cards.total > cards.size && <div className="pagination">
              <button className="secondary" disabled={busy || cardPage === 1} onClick={() => void loadCards(session.accessToken, cardFilters, cardPage - 1)}>Trang trước</button>
              <span>Trang {cardPage} / {Math.ceil(cards.total / cards.size)}</span>
              <button className="secondary" disabled={busy || cardPage * cards.size >= cards.total} onClick={() => void loadCards(session.accessToken, cardFilters, cardPage + 1)}>Trang sau</button>
            </div>}
          </section>
          </>}
        </>
      )}
      {error && <p role="alert" className="error">{error}</p>}
    </main>
  );
}

createRoot(document.getElementById("root")!).render(<App />);
