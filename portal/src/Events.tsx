import { useState } from "react";
import type { AccessEvent, Api, Page } from "./api";
import { startOfToday } from "./Overview";
import { EventList, ListState, Pager, useLoad } from "./shared";

export type Range = "" | "today" | "week" | "custom";
const ranges: { id: Range; label: string }[] = [
  { id: "", label: "Tất cả" },
  { id: "today", label: "Hôm nay" },
  { id: "week", label: "7 ngày" },
  { id: "custom", label: "Chọn thời gian" },
];
const vietnamTime = (value: string) => new Date(`${value}:00+07:00`);

export function Events({ api, startDenied, onCard }: {
  api: Api; startDenied: boolean; onCard: (cardId: string) => void;
}) {
  const [range, setRange] = useState<Range>(startDenied ? "today" : "");
  const [denied, setDenied] = useState(startDenied);
  const [direction, setDirection] = useState("");
  const [cardId, setCardId] = useState("");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [page, setPage] = useState(1);
  const invalidRange = range === "custom" && from !== "" && to !== "" && vietnamTime(from) >= vietnamTime(to);

  const { data, error, busy, reload } = useLoad(async () => {
    const query = new URLSearchParams({ page: String(page), size: "20" });
    if (denied) query.set("result", "DENY");
    if (direction) query.set("direction", direction);
    if (/^[A-Za-z0-9_-]{1,32}$/.test(cardId)) query.set("cardId", cardId);
    if (range === "today") query.set("from", startOfToday().toISOString());
    if (range === "week") query.set("from", new Date(startOfToday().getTime() - 6 * 86_400_000).toISOString());
    if (range === "custom" && !invalidRange) {
      if (from) query.set("from", vietnamTime(from).toISOString());
      if (to) query.set("to", vietnamTime(to).toISOString());
    }
    return api<Page<AccessEvent>>(`/access/events?${query}`);
  }, [range, denied, direction, cardId, from, to, page]);

  const change = <T,>(set: (value: T) => void) => (value: T) => { set(value); setPage(1); };

  return (
    <>
      <header className="page-head">
        <h1>Nhật ký</h1>
        <p>{data ? `${data.total} lượt · giờ Việt Nam` : ""}</p>
        <button onClick={reload}>Làm mới</button>
      </header>
      <div className="toolbar">
        <div className="chips">
          {ranges.map(item => (
            <button key={item.id} className={range === item.id ? "chip active" : "chip"}
              onClick={() => change(setRange)(item.id)}>{item.label}</button>
          ))}
          <button className={denied ? "chip active" : "chip"} aria-pressed={denied}
            onClick={() => change(setDenied)(!denied)}>Chỉ từ chối</button>
        </div>
        <select aria-label="Chiều" value={direction} onChange={event => change(setDirection)(event.target.value)}>
          <option value="">Cả hai chiều</option>
          <option value="IN">Vào</option>
          <option value="OUT">Ra</option>
        </select>
        <input aria-label="Mã thẻ" placeholder="Mã thẻ (đầy đủ)" maxLength={32} value={cardId}
          onChange={event => change(setCardId)(event.target.value.trim())} />
        {range === "custom" && (
          <div className="custom-range">
            <label>Từ<input type="datetime-local" value={from} onChange={event => change(setFrom)(event.target.value)} /></label>
            <label>Đến trước<input type="datetime-local" value={to} onChange={event => change(setTo)(event.target.value)} /></label>
          </div>
        )}
      </div>
      {invalidRange && <p className="bad-text" role="alert">Thời điểm kết thúc phải sau thời điểm bắt đầu.</p>}
      <section className="panel">
        <ListState busy={busy} error={error} page={data} empty="Không có lượt phù hợp." />
        {data && <EventList events={data.items} onCard={onCard} />}
        <Pager page={data} onPage={setPage} />
      </section>
    </>
  );
}
