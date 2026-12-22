import type { AccessEvent, Api, Card, Page } from "./api";
import { EventList, household, ListState, useLoad } from "./shared";

/** Đầu ngày hôm nay theo giờ Việt Nam. */
export function startOfToday() {
  const day = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Ho_Chi_Minh" }).format(new Date());
  return new Date(`${day}T00:00:00+07:00`);
}

export function Overview({ api, onCard, onDenied }: {
  api: Api; onCard: (cardId: string) => void; onDenied: () => void;
}) {
  const { data, error, busy } = useLoad(async () => {
    const today = encodeURIComponent(startOfToday().toISOString());
    const [latest, all, denied, blocked, locked] = await Promise.all([
      api<Page<AccessEvent>>("/access/events?size=8"),
      api<Page<AccessEvent>>(`/access/events?size=1&from=${today}`),
      api<Page<AccessEvent>>(`/access/events?size=1&result=DENY&from=${today}`),
      api<Page<Card>>("/cards?size=5&pinBlocked=true"),
      api<Page<Card>>("/cards?size=1&status=LOCKED"),
    ]);
    return { latest, all, denied, blocked, locked };
  }, [], 5000);

  return (
    <>
      <header className="page-head">
        <h1>Tổng quan</h1>
        <p>Tự cập nhật mỗi 5 giây</p>
      </header>
      <div className="stats">
        <div className="stat"><span>Lượt hôm nay</span><strong>{data?.all.total ?? "–"}</strong></div>
        <button className="stat" onClick={onDenied}>
          <span>Bị từ chối hôm nay</span>
          <strong className={data?.denied.total ? "bad-text" : ""}>{data?.denied.total ?? "–"}</strong>
        </button>
        <div className="stat"><span>Thẻ đang khóa PIN</span><strong>{data?.blocked.total ?? "–"}</strong></div>
        <div className="stat"><span>Thẻ đang bị khóa</span><strong>{data?.locked.total ?? "–"}</strong></div>
      </div>

      {data && data.blocked.items.length > 0 && (
        <section className="panel attention">
          <h2>Cần xử lý</h2>
          <ul className="rows">
            {data.blocked.items.map(card => (
              <li key={card.cardId}>
                <button className="row" onClick={() => onCard(card.cardId)}>
                  <span className="who"><strong>{card.residentName ?? card.cardId}</strong><small>{household(card)}</small></span>
                  <span className="badge warn">Khóa PIN</span>
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}

      <section className="panel">
        <h2>Lượt mới nhất</h2>
        <ListState busy={busy} error={error} page={data?.latest ?? null} empty="Chưa có lượt ra vào nào." />
        {data && <EventList events={data.latest.items} onCard={onCard} />}
      </section>
    </>
  );
}
