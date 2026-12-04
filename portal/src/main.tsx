import { FormEvent, useState } from "react";
import { createRoot } from "react-dom/client";
import "./style.css";

type Session = { accessToken: string; expiresAt: string };
type Event = {
  eventId: string;
  cardId: string;
  gateId: string;
  direction: "IN" | "OUT";
  occurredAt: string;
  result: "ALLOW" | "DENY";
  reasonCode: string;
};
type EventPage = { items: Event[]; page: number; size: number; total: number };
type Filters = { cardId: string; direction: string; result: string };

const emptyFilters: Filters = { cardId: "", direction: "", result: "" };
const dateFormat = new Intl.DateTimeFormat("vi-VN", {
  timeZone: "Asia/Ho_Chi_Minh",
  dateStyle: "short",
  timeStyle: "medium",
});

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
    if (session) void loadEvents(session.accessToken, draft, 1);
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
          <section className="intro">
            <div><h2>Lượt ra vào</h2><p>Thời gian hiển thị theo giờ Việt Nam.</p></div>
            <button className="secondary" disabled={busy} onClick={() => void loadEvents(session.accessToken, filters, page)}>Làm mới</button>
          </section>
          <form className="filters" onSubmit={search}>
            <label>Mã thẻ<input placeholder="Ví dụ SIM-…" pattern="[A-Za-z0-9_-]{1,32}" value={draft.cardId} onChange={event => setDraft({ ...draft, cardId: event.target.value })} /></label>
            <label>Chiều<select value={draft.direction} onChange={event => setDraft({ ...draft, direction: event.target.value })}><option value="">Tất cả</option><option value="IN">Vào</option><option value="OUT">Ra</option></select></label>
            <label>Kết quả<select value={draft.result} onChange={event => setDraft({ ...draft, result: event.target.value })}><option value="">Tất cả</option><option value="ALLOW">Cho phép</option><option value="DENY">Từ chối</option></select></label>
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
                    <td>{item.direction === "IN" ? "Vào" : "Ra"}</td>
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
        </>
      )}
      {error && <p role="alert" className="error">{error}</p>}
    </main>
  );
}

createRoot(document.getElementById("root")!).render(<App />);
