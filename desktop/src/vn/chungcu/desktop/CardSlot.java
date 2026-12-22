package vn.chungcu.desktop;

import javax.smartcardio.CardTerminal;
import javax.smartcardio.TerminalFactory;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Một khe cắm thẻ, giống một đầu đọc thật. Quầy và cổng mỗi nơi một khe nhưng chung bộ thẻ giả lập;
 * một thẻ chỉ nằm trong một khe tại một thời điểm. Mọi lời gọi chạm tới thẻ phải chạy trên cùng một luồng nền.
 */
public class CardSlot {
    /** PIN ban đầu của thẻ giả lập mới tạo. */
    public static final String SIM_INITIAL_PIN = "123456";

    private final Set<String> simCards;
    private final List<CardSlot> slots;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile CardTransport transport;
    private volatile String label = "";
    /** Thẻ giả lập vừa tạo mà chưa cấp: chỉ được có một. */
    private volatile String pendingSim;

    public CardSlot() {
        simCards = new LinkedHashSet<>(SimCardTransport.savedIds());
        slots = new CopyOnWriteArrayList<>();
        slots.add(this);
    }

    private CardSlot(CardSlot first) {
        simCards = first.simCards;
        slots = first.slots;
        slots.add(this);
    }

    /** Thêm một khe ở nơi khác, dùng chung bộ thẻ giả lập. */
    public CardSlot another() {
        return new CardSlot(this);
    }

    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    public boolean present() {
        return transport != null;
    }

    /** Mô tả thẻ đang cắm: mã thẻ giả lập hoặc tên đầu đọc. */
    public String label() {
        return label;
    }

    public SmartCardService card() {
        return new SmartCardService(transport);
    }

    public List<String> simCards() {
        synchronized (simCards) {
            return new ArrayList<>(simCards);
        }
    }

    public String pendingSim() {
        return pendingSim;
    }

    /** Tạo và cắm một thẻ giả lập trắng. Từ chối khi còn thẻ vừa tạo chưa cấp, để không sinh thẻ hàng loạt. */
    public String createSim(String adminPem) {
        if (pendingSim != null) {
            throw new IllegalStateException("Thẻ " + pendingSim + " vừa tạo chưa cấp. Hãy cấp hoặc xóa nó trước.");
        }
        String cardId = "SIM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        pendingSim = cardId;
        insertSim(cardId, adminPem);
        return cardId;
    }

    public void discardSim(String cardId) {
        if (cardId.equals(pendingSim)) {
            pendingSim = null;
        }
        synchronized (simCards) {
            simCards.remove(cardId);
        }
        slots.forEach(slot -> slot.eject(cardId));
        SimCardTransport.forget(cardId);
        slots.forEach(slot -> slot.listeners.forEach(Runnable::run));
    }

    public void markIssued(String cardId) {
        SimCardTransport.persist(cardId);
        if (cardId.equals(pendingSim)) {
            pendingSim = null;
        }
    }

    /** Cắm thẻ giả lập; mã chưa từng dùng thì tạo thẻ trắng mang khóa quản trị {@code adminPem}. */
    public void insertSim(String cardId, String adminPem) {
        // Rút khỏi khe đang giữ thẻ này trước, như cầm thẻ thật sang chỗ khác.
        slots.stream().filter(slot -> slot != this).forEach(slot -> slot.eject(cardId));
        SimCardTransport sim = new SimCardTransport(cardId, SIM_INITIAL_PIN, adminPem);
        sim.connect();
        boolean created;
        synchronized (simCards) {
            created = simCards.add(cardId);
        }
        replace(sim, cardId);
        if (created) {
            slots.stream().filter(slot -> slot != this).forEach(slot -> slot.listeners.forEach(Runnable::run));
        }
    }

    private void eject(String cardId) {
        if (cardId.equals(label)) {
            replace(null, "");
        }
    }

    public void insertReader(String readerName) throws Exception {
        PcscCardTransport pcsc = new PcscCardTransport(readerName);
        pcsc.connect();
        replace(pcsc, readerName);
    }

    /** Theo dõi đầu đọc thật: tự nhận thẻ khi đặt vào, tự bỏ khi rút ra. */
    public void pollReader(String readerName) {
        try {
            CardTerminal terminal = TerminalFactory.getDefault().terminals().getTerminal(readerName);
            boolean inserted = terminal != null && terminal.isCardPresent();
            if (transport == null && inserted) {
                insertReader(readerName);
            } else if (transport instanceof PcscCardTransport && !inserted) {
                remove();
            }
        } catch (Exception ignored) {
            // Thẻ lạ hoặc rút giữa chừng: lần quét sau thử lại.
        }
    }

    public void remove() {
        if (transport != null) {
            replace(null, "");
        }
    }

    private void replace(CardTransport next, String nextLabel) {
        CardTransport previous = transport;
        transport = next;
        label = nextLabel;
        if (previous != null && previous != next) {
            previous.disconnect();
        }
        listeners.forEach(Runnable::run);
    }
}
