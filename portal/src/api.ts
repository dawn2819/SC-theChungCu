export type Page<T> = { items: T[]; page: number; size: number; total: number };

export type AccessEvent = {
  eventId: string;
  cardId: string;
  gateId: string;
  direction: "IN" | "OUT" | null;
  occurredAt: string;
  receivedAt: string;
  source: "SERVER" | "GATE" | "MANAGER";
  result: "ALLOW" | "DENY";
  reasonCode: string;
  room: string | null;
  memberNo: number | null;
  residentName: string | null;
};

export type Card = {
  cardId: string;
  status: "ACTIVE" | "LOCKED" | "CANCELLED";
  issuedAt: string;
  pinBlocked: boolean;
  floor: number | null;
  room: string | null;
  memberNo: number | null;
  householdHead: boolean;
  residentName: string | null;
};

export type Unblock = {
  requestId: string;
  targetGateId: string;
  status: "PENDING" | "SUCCEEDED" | "FAILED";
  requestedAt: string;
};

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

export type Api = <T>(path: string, options?: { method?: "POST" | "PATCH"; body?: object }) => Promise<T>;

const messages: Record<number, string> = {
  400: "Dữ liệu chưa hợp lệ. Kiểm tra lại rồi thử lại.",
  401: "Sai tài khoản, mật khẩu hoặc phiên đăng nhập đã hết.",
  404: "Không tìm thấy đối tượng.",
  409: "Yêu cầu bị trùng với một yêu cầu đang chờ.",
};

export function createApi(token: string | null, onExpired: () => void): Api {
  return async <T,>(path: string, options: { method?: "POST" | "PATCH"; body?: object } = {}) => {
    let response: Response;
    try {
      response = await fetch(`/api/v1${path}`, {
        method: options.method ?? "GET",
        headers: {
          ...(options.body ? { "Content-Type": "application/json" } : {}),
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        body: options.body ? JSON.stringify(options.body) : undefined,
      });
    } catch {
      throw new ApiError(0, "Không kết nối được máy chủ.");
    }
    if (!response.ok) {
      if (response.status === 401 && token) onExpired();
      throw new ApiError(response.status, messages[response.status] ?? `Máy chủ đang lỗi (HTTP ${response.status}).`);
    }
    return response.json() as Promise<T>;
  };
}
