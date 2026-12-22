package vn.chungcu.desktop;

import java.util.Base64;

/** Nghiệp vụ tại quầy: cấp thẻ theo hộ, chủ hộ duyệt, xem và sửa hồ sơ. */
public class IssueService {
    /** Tình trạng một phòng trước khi cấp thêm thẻ. */
    public record Household(String room, String nextResidentCode, BackendApiClient.IssuedCard head) {
        /** Chủ hộ còn dùng được thẻ thì phải duyệt thẻ mới. */
        public boolean needsApproval() {
            return head != null && "ACTIVE".equals(head.status());
        }
    }

    /** Hồ sơ do cư dân khai; mã cư dân và phòng do hệ thống đánh. */
    public record Resident(String name, String phone, String plate) {}

    private final CardSlot slot;
    private final BackendApiClient api;
    private final GateService gate;
    /** Thẻ đã đăng ký nhưng chưa đổi PIN xong, để bấm lại không bị báo trùng. */
    private String registeredCardId;

    public IssueService(CardSlot slot, BackendApiClient api, GateService gate) {
        this.slot = slot;
        this.api = api;
        this.gate = gate;
    }

    public static String roomCode(int floor, int roomNo) {
        return String.format("%d%02d", floor, roomNo);
    }

    public Household household(int floor, int roomNo) throws Exception {
        String room = roomCode(floor, roomNo);
        BackendApiClient.IssuedCard head = null;
        int last = 0;
        for (BackendApiClient.IssuedCard card : api.listCards("", "", room).items()) {
            last = Math.max(last, card.memberNo());
            if (card.householdHead()) {
                head = card;
            }
        }
        return new Household(room, BackendApiClient.IssuedCard.residentCode(room, last + 1), head);
    }

    /** Thẻ chủ hộ đang cắm ký thử thách của máy chủ sau khi chủ hộ nhập đúng PIN. */
    public BackendApiClient.Approval approveByHead(String headCardId, String pin, String action, String targetCardId)
            throws Exception {
        SmartCardService card = inserted(headCardId);
        BackendApiClient.HouseholdChallenge challenge = api.householdChallenge(headCardId, action, targetCardId);
        try {
            byte[] signature = card.signAccess(pin, challenge.payload());
            return new BackendApiClient.Approval(challenge.challengeId(), Base64.getEncoder().encodeToString(signature));
        } catch (SmartCardService.CardException ex) {
            gate.reportPinFailure(card, ex);
            throw ex;
        }
    }

    /**
     * Ghi hồ sơ, đăng ký khóa công khai, rồi đổi sang PIN của cư dân. PIN đổi sau cùng để một lần thất
     * bại giữa chừng vẫn bấm lại được với PIN ban đầu. Trả về mã cư dân.
     */
    public String issue(String cardId, String initialPin, String newPin, int floor, int roomNo, Resident resident,
            BackendApiClient.Approval approval) throws Exception {
        if (newPin == null || !newPin.matches("\\d{6}")) {
            throw new IllegalArgumentException("PIN mới phải gồm đúng 6 chữ số.");
        }
        SmartCardService card = inserted(cardId);
        String code;
        if (cardId.equals(registeredCardId)) {
            code = api.findCard(cardId).residentCode();
        } else {
            String room = roomCode(floor, roomNo);
            code = household(floor, roomNo).nextResidentCode();
            write(card, initialPin, profile(code, room, resident));
            String assigned = api.issueCard(cardId, card.getPublicKeyPem(), floor, roomNo, approval,
                    resident.name().trim()).residentCode();
            registeredCardId = cardId;
            if (!assigned.equals(code)) {
                code = assigned;
                write(card, initialPin, profile(code, room, resident));
            }
        }
        try {
            card.changePin(initialPin, newPin);
        } catch (SmartCardService.CardException ex) {
            gate.reportPinFailure(card, ex);
            throw ex;
        }
        registeredCardId = null;
        slot.markIssued(cardId);
        return code;
    }

    /** Đọc hồ sơ: phải cắm đúng thẻ và chủ thẻ tự nhập PIN. */
    public SmartCardService.ResidentProfile read(String cardId, String pin) throws Exception {
        SmartCardService card = inserted(cardId);
        try {
            return card.readProfile(pin);
        } catch (SmartCardService.CardException ex) {
            gate.reportPinFailure(card, ex);
            throw ex;
        }
    }

    public void update(String cardId, String pin, SmartCardService.ResidentProfile profile) throws Exception {
        write(inserted(cardId), pin, profile);
        api.updateResidentName(cardId, profile.hoten());
    }

    /**
     * Xóa trắng thông tin cá nhân trên thẻ và họ tên trên máy chủ. Applet bắt buộc các trường chính
     * khác rỗng nên ghi dấu gạch; mã cư dân và phòng giữ lại.
     */
    public void wipe(String cardId, String pin) throws Exception {
        SmartCardService.ResidentProfile old = read(cardId, pin);
        write(inserted(cardId), pin,
                new SmartCardService.ResidentProfile(old.maCD(), old.maphong(), "-", "-", ""));
        api.updateResidentName(cardId, "");
    }

    private static SmartCardService.ResidentProfile profile(String code, String room, Resident resident) {
        return new SmartCardService.ResidentProfile(code, room, resident.name(), resident.phone(), resident.plate());
    }

    private SmartCardService inserted(String cardId) throws Exception {
        if (!slot.present()) {
            throw new IllegalStateException("Chưa có thẻ trên đầu đọc. Hãy cắm thẻ " + cardId + ".");
        }
        SmartCardService card = slot.card();
        String actual = card.getInfo().cardId();
        if (!actual.equals(cardId)) {
            throw new IllegalStateException("Đang cắm thẻ " + actual + ". Hãy cắm đúng thẻ " + cardId + ".");
        }
        return card;
    }

    private void write(SmartCardService card, String pin, SmartCardService.ResidentProfile profile) throws Exception {
        try {
            card.writeProfile(pin, profile);
        } catch (SmartCardService.CardException ex) {
            gate.reportPinFailure(card, ex);
            throw ex;
        }
    }
}
