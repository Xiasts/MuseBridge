export interface EnvironmentReport {
  machineName: string;
  isHostNameCompatible: boolean;
  originalHostNameBackup: string | null;
  hasBluetoothAdapter: boolean;
  bluetoothAddress: string;
  radioState: string;
  isLowEnergySupported: boolean;
  isPeripheralRoleSupported: boolean;
  isExtendedAdvertisingSupported: boolean;
  maxAdvertisementDataLength: number;
  osVersion: string;
  readyForNativePairing: boolean;
  warnings: string[];
}

export interface PairingStatusSnapshot {
  phase: 'idle' | 'starting' | 'advertising' | 'connected' | 'verifying' | 'completed' | 'error';
  completedSteps: number;
  currentStepLabel: string;
  nodeId: string | null;
  macAddress: string | null;
  vmName: string | null;
  errorMessage: string | null;
  qrPayloadJson: string | null;
  negotiatedMtu: number;
}

export interface PairingLogEvent {
  timestamp: string;
  level: 'info' | 'ok' | 'warn' | 'error';
  step: string;
  message: string;
  isRawFrame: boolean;
}

export interface HostNameActionResult {
  ok: boolean;
  message: string;
  targetName: string;
  rebootRequired: boolean;
}

declare global {
  interface Window {
    chrome?: {
      webview?: {
        postMessage(message: unknown): void;
        addEventListener(type: 'message', listener: (ev: { data: unknown }) => void): void;
        removeEventListener(type: 'message', listener: (ev: { data: unknown }) => void): void;
      };
    };
  }
}

type PendingCall = {
  resolve: (data: unknown) => void;
  reject: (err: Error) => void;
};

type EventHandler = (payload: unknown) => void;

class DesktopBridge {
  private pending = new Map<string, PendingCall>();
  private listeners = new Map<string, Set<EventHandler>>();
  private seq = 0;

  readonly isNativeHost = Boolean(window.chrome?.webview);

  constructor() {
    window.chrome?.webview?.addEventListener('message', (ev) => {
      const msg = typeof ev.data === 'string' ? JSON.parse(ev.data) : ev.data;
      if (!msg || typeof msg !== 'object') return;
      const rec = msg as Record<string, unknown>;
      if (rec.type === 'response' && typeof rec.id === 'string') {
        const entry = this.pending.get(rec.id);
        if (!entry) return;
        this.pending.delete(rec.id);
        if (rec.ok) entry.resolve(rec.data);
        else entry.reject(new Error(String(rec.error || '操作失败')));
      } else if (rec.type === 'event' && typeof rec.name === 'string') {
        const handlers = this.listeners.get(rec.name);
        handlers?.forEach((fn) => fn(rec.payload));
      }
    });
  }

  on(eventName: string, handler: EventHandler): () => void {
    let set = this.listeners.get(eventName);
    if (!set) {
      set = new Set();
      this.listeners.set(eventName, set);
    }
    set.add(handler);
    return () => set!.delete(handler);
  }

  async invoke<T>(method: string, params?: Record<string, unknown>): Promise<T> {
    if (!this.isNativeHost) {
      return this.mockInvoke<T>(method);
    }
    const id = `req_${++this.seq}_${Date.now()}`;
    return new Promise<T>((resolve, reject) => {
      this.pending.set(id, {
        resolve: (d) => resolve(d as T),
        reject,
      });
      window.chrome!.webview!.postMessage({ id, method, params: params ?? {} });
    });
  }

  private async mockInvoke<T>(method: string): Promise<T> {
    if (method === 'env.inspect') {
      const mock: EnvironmentReport = {
        machineName: 'MG-WIN',
        isHostNameCompatible: true,
        originalHostNameBackup: 'DESKTOP-PREVIEW',
        hasBluetoothAdapter: true,
        bluetoothAddress: '0x546CEBB7B609',
        radioState: 'On',
        isLowEnergySupported: true,
        isPeripheralRoleSupported: true,
        isExtendedAdvertisingSupported: true,
        maxAdvertisementDataLength: 160,
        osVersion: 'Microsoft Windows NT 10.0.22631.0 (Browser Preview)',
        readyForNativePairing: true,
        warnings: [],
      };
      return mock as T;
    }
    if (method === 'pairing.status') {
      const mock: PairingStatusSnapshot = {
        phase: 'idle',
        completedSteps: 0,
        currentStepLabel: '预览模式（未连接 WebView2 宿主）',
        nodeId: null,
        macAddress: null,
        vmName: null,
        errorMessage: null,
        qrPayloadJson: null,
        negotiatedMtu: 0,
      };
      return mock as T;
    }
    throw new Error('当前处于浏览器静态预览模式，请通过 MuseBridge.Desktop.exe 启动以使用真实蓝牙。');
  }
}

export const desktopBridge = new DesktopBridge();
