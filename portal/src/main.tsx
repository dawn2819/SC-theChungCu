import { FormEvent, useMemo, useState } from "react";
import { createRoot } from "react-dom/client";
import { createApi } from "./api";
import { Cards } from "./Cards";
import { Events } from "./Events";
import { Overview } from "./Overview";
import "./style.css";

type View = "overview" | "cards" | "events";
const views: { id: View; label: string }[] = [
  { id: "overview", label: "Tổng quan" },
  { id: "cards", label: "Thẻ" },
  { id: "events", label: "Nhật ký" },
];

function Login({ onToken, notice }: { onToken: (token: string) => void; notice: string }) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(notice);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError("");
    try {
      const api = createApi(null, () => {});
      const session = await api<{ accessToken: string }>("/auth/login", { method: "POST", body: { username, password } });
      onToken(session.accessToken);
    } catch (cause) {
      setError((cause as Error).message);
      setBusy(false);
    }
  }

  return (
    <main className="login">
      <form className="panel" onSubmit={submit}>
        <h1>Ra vào chung cư</h1>
        <p className="muted">Đăng nhập bằng tài khoản quản trị.</p>
        <label>Tên đăng nhập<input autoComplete="username" required value={username} onChange={event => setUsername(event.target.value)} /></label>
        <label>Mật khẩu<input type="password" autoComplete="current-password" required value={password} onChange={event => setPassword(event.target.value)} /></label>
        <button className="primary" disabled={busy} type="submit">{busy ? "Đang đăng nhập…" : "Đăng nhập"}</button>
        {error && <p className="bad-text" role="alert">{error}</p>}
      </form>
    </main>
  );
}

function App() {
  const [token, setToken] = useState<string | null>(null);
  const [notice, setNotice] = useState("");
  const [view, setView] = useState<View>("overview");
  const [selectedCard, setSelectedCard] = useState("");
  const [startDenied, setStartDenied] = useState(false);
  const api = useMemo(() => createApi(token, () => {
    setNotice("Phiên đăng nhập đã hết. Hãy đăng nhập lại.");
    setToken(null);
  }), [token]);

  if (!token) return <Login notice={notice} onToken={next => { setNotice(""); setView("overview"); setSelectedCard(""); setToken(next); }} />;

  const open = (next: View) => { setView(next); setSelectedCard(""); setStartDenied(false); };
  const openCard = (cardId: string) => { setView("cards"); setSelectedCard(cardId); };

  return (
    <div className="layout">
      <nav className="sidebar" aria-label="Mục quản trị">
        <span className="brand">Ra vào chung cư</span>
        {views.map(item => (
          <button key={item.id} className={view === item.id ? "active" : ""} aria-current={view === item.id ? "page" : undefined}
            onClick={() => open(item.id)}>{item.label}</button>
        ))}
        <button className="logout" onClick={() => setToken(null)}>Đăng xuất</button>
      </nav>
      <main className="content">
        {view === "overview" && <Overview api={api} onCard={openCard} onDenied={() => { setStartDenied(true); setView("events"); }} />}
        {view === "cards" && <Cards api={api} selected={selectedCard} onSelect={setSelectedCard} />}
        {view === "events" && <Events api={api} startDenied={startDenied} onCard={openCard} />}
      </main>
    </div>
  );
}

createRoot(document.getElementById("root")!).render(<App />);
