interface WorkerEvent {
  page?: string;
  action: string;
  payload?: Record<string, unknown>;
  theme?: "light" | "dark";
}

interface RuntimeV2 {
  invoke(method: "camera.scan", params?: Record<string, never>): Promise<{text: string | null}>;
  invoke(method: "vault.status" | "vault.clear", params?: Record<string, never>): Promise<{signedIn: boolean}>;
  invoke(method: "network.request", params: {operation: string; body?: Record<string, unknown>;
    query?: Record<string, string | number | boolean>; summary?: string}):
    Promise<{status?: number; body?: unknown; signedIn?: boolean; code?: string; providers?: string[];
      cancelled?: boolean; verified?: boolean; fields?: Record<string, string>}>;
  invoke(method: "code.qr", params: {text: string}): Promise<{size: number; cells: string}>;
  invoke(method: "checkout.open", params: {provider: "https" | "alipay"}): Promise<{opened: boolean}>;
  invoke(method: "storage.get", params: {key: string}): Promise<{value: string}>;
  invoke(method: "storage.set", params: {key: string; value: string}): Promise<{value: string}>;
  invoke(method: "localDevice.state", params: {type: "flow" | "lock"}):
    Promise<{ready: boolean; state?: string; bound?: boolean; permission?: boolean; bluetooth?: boolean; receipt?: string}>;
  invoke(method: "localDevice.setup", params: {type: "flow" | "lock"}): Promise<{status: string}>;
  invoke(method: "localDevice.permission", params: {type: "lock"}): Promise<{status: string}>;
  invoke(method: "localDevice.run", params: {type: "flow"; command: "start" | "stop"} |
    {type: "lock"; command: "unlock"}): Promise<{status: string}>;
  invoke(method: "localTask.status" | "localTask.authorize"):
    Promise<{consented?: boolean; running?: boolean; legacyEnabled?: boolean; status?: string}>;
  invoke(method: "localTask.run"): Promise<{status: string}>;
  invoke(method: "schedule.state" | "schedule.disable" | "schedule.permission", params: {job: string}):
    Promise<{enabled?: boolean; permitted?: boolean; minute?: number; last?: string; status?: string}>;
  invoke(method: "schedule.set", params: {job: string; minute: number}):
    Promise<{enabled?: boolean; permitted?: boolean; minute?: number; last?: string; status?: string}>;
}

declare const ww: RuntimeV2;
declare const WaterWidget: {
  run<T extends object>(action: string, payload?: Record<string, unknown>): Promise<T>;
};
