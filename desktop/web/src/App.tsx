import { useEffect, useMemo, useRef, useState } from 'react';
import QRCode from 'qrcode';
import {
  Bluetooth,
  CheckCircle2,
  AlertTriangle,
  RefreshCw,
  Sun,
  Moon,
  HelpCircle,
  ExternalLink,
  Eye,
  EyeOff,
  Play,
  Square,
  Download,
  Trash2,
  Laptop,
  RotateCcw,
  ShieldCheck,
  Terminal,
  Cpu,
  QrCode,
  Loader2,
  Maximize2,
  Languages,
} from 'lucide-react';
import {
  desktopBridge,
  type EnvironmentReport,
  type HostNameActionResult,
  type PairingLogEvent,
  type PairingStatusSnapshot,
} from './bridge';
import { detectInitialLang, STRINGS, type Lang } from './i18n';

const SDK_TOKEN_URL = 'https://gadgets.muse.ai/settings/sdk-tokens';

function getRenderedScheme(): 'light' | 'dark' {
  const meta = document.querySelector('meta[name="color-scheme"]')?.getAttribute('content');
  if (meta === 'light' || meta === 'dark') return meta;
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

export default function App() {
  const [lang, setLang] = useState<Lang>(() => detectInitialLang());
  const t = STRINGS[lang];

  const [env, setEnv] = useState<EnvironmentReport | null>(null);
  const [envLoading, setEnvLoading] = useState(true);
  const [status, setStatus] = useState<PairingStatusSnapshot>({
    phase: 'idle',
    completedSteps: 0,
    currentStepLabel: '准备就绪',
    nodeId: null,
    macAddress: null,
    vmName: null,
    errorMessage: null,
    qrPayloadJson: null,
    negotiatedMtu: 0,
  });
  const [logs, setLogs] = useState<PairingLogEvent[]>([]);
  const [showRawLogs, setShowRawLogs] = useState(false);
  const [activeTab, setActiveTab] = useState<'logs' | 'diag'>('logs');

  const [sdkToken, setSdkToken] = useState('');
  const [showToken, setShowToken] = useState(false);
  const [busyAction, setBusyAction] = useState(false);
  const [banner, setBanner] = useState<{ tone: 'ok' | 'warn' | 'error'; text: string } | null>(null);
  const [qrDataUrl, setQrDataUrl] = useState<string>('');
  const [renderedScheme, setRenderedScheme] = useState<'light' | 'dark'>(() => getRenderedScheme());

  const hostDialogRef = useRef<HTMLDialogElement>(null);
  const helpDialogRef = useRef<HTMLDialogElement>(null);
  const qrDialogRef = useRef<HTMLDialogElement>(null);
  const [hostDialogMode, setHostDialogMode] = useState<'switch' | 'restore'>('switch');
  const [customRestoreName, setCustomRestoreName] = useState('');

  const toggleLang = () => {
    const next: Lang = lang === 'zh' ? 'en' : 'zh';
    setLang(next);
    try {
      localStorage.setItem('musebridge-lang', next);
    } catch {
      // ignore
    }
  };

  const refreshEnv = async () => {
    setEnvLoading(true);
    try {
      const report = await desktopBridge.invoke<EnvironmentReport>('env.inspect');
      setEnv(report);
    } catch (e) {
      setBanner({ tone: 'error', text: (e as Error).message });
    } finally {
      setEnvLoading(false);
    }
  };

  useEffect(() => {
    void refreshEnv();
    void desktopBridge
      .invoke<PairingStatusSnapshot>('pairing.status')
      .then((snap) => setStatus(snap))
      .catch(() => {});

    const offStatus = desktopBridge.on('pairing.status', (payload) => {
      setStatus(payload as PairingStatusSnapshot);
    });
    const offLog = desktopBridge.on('pairing.log', (payload) => {
      const entry = payload as PairingLogEvent;
      setLogs((prev) => [...prev.slice(-299), entry]);
    });

    const onStorage = (e: StorageEvent) => {
      if (e.key !== 'color-scheme') return;
      const meta = document.querySelector('meta[name="color-scheme"]');
      meta?.setAttribute('content', e.newValue === 'light' || e.newValue === 'dark' ? e.newValue : 'light dark');
      setRenderedScheme(getRenderedScheme());
    };
    const mql = window.matchMedia('(prefers-color-scheme: dark)');
    const onMedia = () => setRenderedScheme(getRenderedScheme());
    window.addEventListener('storage', onStorage);
    mql.addEventListener('change', onMedia);
    return () => {
      offStatus();
      offLog();
      window.removeEventListener('storage', onStorage);
      mql.removeEventListener('change', onMedia);
    };
  }, []);

  useEffect(() => {
    if (!status.qrPayloadJson) {
      setQrDataUrl('');
      return;
    }
    let cancelled = false;
    QRCode.toString(status.qrPayloadJson, {
      type: 'svg',
      errorCorrectionLevel: 'L',
      margin: 3,
      color: { dark: '#000000', light: '#ffffff' },
    })
      .then((svg) => {
        if (!cancelled) {
          setQrDataUrl(`data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`);
        }
      })
      .catch(() => {
        if (!cancelled) setQrDataUrl('');
      });
    return () => {
      cancelled = true;
    };
  }, [status.qrPayloadJson]);

  const toggleTheme = () => {
    const current = getRenderedScheme();
    const target: 'light' | 'dark' = current === 'dark' ? 'light' : 'dark';
    const system: 'light' | 'dark' = window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
    const meta = document.querySelector('meta[name="color-scheme"]');
    try {
      if (target === system) {
        localStorage.removeItem('color-scheme');
        meta?.setAttribute('content', 'light dark');
      } else {
        localStorage.setItem('color-scheme', target);
        meta?.setAttribute('content', target);
      }
    } catch {
      meta?.setAttribute('content', target);
    }
    setRenderedScheme(target);
  };

  const isPairingActive =
    status.phase === 'starting' ||
    status.phase === 'advertising' ||
    status.phase === 'connected' ||
    status.phase === 'verifying';

  const handleStartPairing = async () => {
    const trimmed = sdkToken.trim();
    if (!trimmed.startsWith('mgst_')) {
      setBanner({ tone: 'warn', text: t.bannerInvalidToken });
      return;
    }
    setBanner(null);
    setLogs([]);
    setBusyAction(true);
    try {
      await desktopBridge.invoke('pairing.start', { sdkToken: trimmed });
    } catch (e) {
      setBanner({ tone: 'error', text: (e as Error).message });
    } finally {
      setBusyAction(false);
    }
  };

  const handleStopPairing = async () => {
    setBusyAction(true);
    try {
      await desktopBridge.invoke('pairing.stop');
    } catch (e) {
      setBanner({ tone: 'error', text: (e as Error).message });
    } finally {
      setBusyAction(false);
    }
  };

  const handleExportJson = async () => {
    try {
      const res = await desktopBridge.invoke<{ exported: boolean; path: string }>('pairing.exportJson');
      if (res.exported) {
        setBanner({ tone: 'ok', text: t.bannerExported(res.path) });
      }
    } catch (e) {
      setBanner({ tone: 'error', text: (e as Error).message });
    }
  };

  const handleClearSecret = async () => {
    try {
      await desktopBridge.invoke('pairing.clearSecret');
      setBanner({ tone: 'ok', text: t.bannerCleared });
    } catch (e) {
      setBanner({ tone: 'error', text: (e as Error).message });
    }
  };

  const openHostDialog = (mode: 'switch' | 'restore') => {
    setHostDialogMode(mode);
    setCustomRestoreName(env?.originalHostNameBackup ?? '');
    hostDialogRef.current?.showModal();
  };

  const handleHostDialogClose = async () => {
    const dlg = hostDialogRef.current;
    if (!dlg) return;
    const action = dlg.returnValue;
    dlg.returnValue = '';
    if (action !== 'confirm') return;

    setBusyAction(true);
    try {
      const res =
        hostDialogMode === 'switch'
          ? await desktopBridge.invoke<HostNameActionResult>('host.switchToMgWin')
          : await desktopBridge.invoke<HostNameActionResult>('host.restoreOriginal', {
              customName: customRestoreName.trim() || undefined,
            });
      setBanner({ tone: res.ok ? 'ok' : 'warn', text: res.message });
      await refreshEnv();
    } catch (e) {
      setBanner({ tone: 'error', text: (e as Error).message });
    } finally {
      setBusyAction(false);
    }
  };

  const visibleLogs = useMemo(
    () => (showRawLogs ? logs : logs.filter((l) => !l.isRawFrame)),
    [logs, showRawLogs]
  );

  return (
    <div className="flex h-full flex-col">
      {/* Top Bar */}
      <header
        className="flex shrink-0 items-center justify-between px-5 py-3"
        style={{ backgroundColor: 'var(--bg-surface)', borderBottom: '1px solid var(--border-default)' }}
      >
        <div className="flex items-center gap-3">
          <div
            className="flex h-8 w-8 items-center justify-center rounded-lg"
            style={{ backgroundColor: 'var(--accent)', color: '#ffffff' }}
          >
            <Bluetooth className="h-4 w-4" />
          </div>
          <div className="flex items-center gap-2">
            <span className="text-[15px] font-semibold tracking-tight">MuseBridge</span>
            <span
              className="rounded-md px-1.5 py-0.5 text-[11px] font-medium"
              style={{ backgroundColor: 'var(--bg-subtle)', color: 'var(--text-secondary)' }}
            >
              {t.subtitle}
            </span>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => void refreshEnv()}
            disabled={envLoading}
            className="btn-secondary flex items-center gap-1.5 px-3 py-1.5 text-xs"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${envLoading ? 'animate-spin' : ''}`} />
            {t.recheck}
          </button>
          <button
            type="button"
            onClick={() => helpDialogRef.current?.showModal()}
            className="btn-secondary flex items-center gap-1.5 px-3 py-1.5 text-xs"
          >
            <HelpCircle className="h-3.5 w-3.5" />
            {t.help}
          </button>
          <button
            type="button"
            onClick={toggleLang}
            aria-label={t.switchLangLabel}
            title={t.switchLangLabel}
            className="btn-secondary flex h-8 items-center gap-1 px-2.5 text-xs font-semibold"
          >
            <Languages className="h-3.5 w-3.5" />
            {lang === 'zh' ? 'EN' : '中'}
          </button>
          <button
            type="button"
            onClick={toggleTheme}
            aria-label={renderedScheme === 'dark' ? t.switchToLight : t.switchToDark}
            className="btn-secondary flex h-8 w-8 items-center justify-center"
            title={renderedScheme === 'dark' ? t.switchToLight : t.switchToDark}
          >
            {renderedScheme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
          </button>
        </div>
      </header>

      {/* Environment Strip */}
      <div
        className="flex shrink-0 flex-wrap items-center gap-2.5 px-5 py-2.5 text-xs"
        style={{ backgroundColor: 'var(--bg-canvas)', borderBottom: '1px solid var(--border-default)' }}
      >
        <StatusPill
          ok={env?.radioState === 'On'}
          label={env ? (env.radioState === 'On' ? t.btOn : t.btState(env.radioState)) : t.btChecking}
        />
        <StatusPill
          ok={Boolean(env?.isPeripheralRoleSupported)}
          label={env?.isPeripheralRoleSupported ? t.peripheralOk : t.peripheralNo}
        />
        <StatusPill
          ok={Boolean(env?.isHostNameCompatible)}
          warn={Boolean(env && !env.isHostNameCompatible)}
          label={env ? t.hostLabel(env.machineName, env.isHostNameCompatible) : t.hostChecking}
        />
        {!desktopBridge.isNativeHost && (
          <span
            className="ml-auto rounded-md px-2 py-0.5 text-[11px]"
            style={{ backgroundColor: 'var(--warn-bg)', color: 'var(--warn-fg)' }}
          >
            {t.browserPreview}
          </span>
        )}
      </div>

      {/* Transient Feedback Banner */}
      {banner && (
        <div
          className="mx-5 mt-3 flex items-center justify-between rounded-lg px-3.5 py-2.5 text-xs"
          style={{
            backgroundColor:
              banner.tone === 'ok'
                ? 'var(--ok-bg)'
                : banner.tone === 'warn'
                ? 'var(--warn-bg)'
                : 'var(--danger-bg)',
            color:
              banner.tone === 'ok'
                ? 'var(--ok-fg)'
                : banner.tone === 'warn'
                ? 'var(--warn-fg)'
                : 'var(--danger-fg)',
            border: `1px solid ${
              banner.tone === 'ok'
                ? 'var(--ok-border)'
                : banner.tone === 'warn'
                ? 'var(--warn-border)'
                : 'var(--danger-border)'
            }`,
          }}
        >
          <span>{banner.text}</span>
          <button type="button" onClick={() => setBanner(null)} className="ml-4 font-medium underline">
            {t.close}
          </button>
        </div>
      )}

      {/* Main Bento Grid */}
      <main className="grid min-h-0 flex-1 grid-cols-1 gap-4 overflow-auto p-5 lg:grid-cols-[380px_1fr]">
        {/* Left Column: Controls */}
        <section className="flex flex-col gap-4">
          {/* Card 1: Hostname Helper */}
          <div className="surface-card p-4">
            <div className="mb-3 flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Laptop className="h-4 w-4" style={{ color: 'var(--text-secondary)' }} />
                <h2 className="text-sm font-semibold">{t.hostCardTitle}</h2>
              </div>
              <span
                className="font-mono-num rounded-md px-2 py-0.5 text-xs font-medium"
                style={{
                  backgroundColor: env?.isHostNameCompatible ? 'var(--ok-bg)' : 'var(--warn-bg)',
                  color: env?.isHostNameCompatible ? 'var(--ok-fg)' : 'var(--warn-fg)',
                }}
              >
                {env?.machineName ?? '—'}
              </span>
            </div>

            <p className="text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
              {t.hostCardDescBefore}{' '}
              <code className="font-mono-num font-semibold" style={{ color: 'var(--text-primary)' }}>
                MG-WIN
              </code>{' '}
              {t.hostCardDescAfter}
            </p>

            {env?.originalHostNameBackup && (
              <div
                className="mt-2.5 flex items-center justify-between rounded-lg px-3 py-2 text-xs"
                style={{ backgroundColor: 'var(--bg-subtle)' }}
              >
                <span style={{ color: 'var(--text-secondary)' }}>{t.backupHostLabel}</span>
                <span className="font-mono-num font-semibold">{env.originalHostNameBackup}</span>
              </div>
            )}

            <div className="mt-3 flex gap-2">
              {!env?.isHostNameCompatible ? (
                <button
                  type="button"
                  disabled={busyAction || isPairingActive}
                  onClick={() => openHostDialog('switch')}
                  className="btn-primary flex flex-1 items-center justify-center gap-1.5 px-3 py-2 text-xs"
                >
                  <Laptop className="h-3.5 w-3.5" />
                  {t.switchToMgWin}
                </button>
              ) : (
                <button
                  type="button"
                  disabled={busyAction || isPairingActive}
                  onClick={() => openHostDialog('restore')}
                  className="btn-secondary flex flex-1 items-center justify-center gap-1.5 px-3 py-2 text-xs"
                >
                  <RotateCcw className="h-3.5 w-3.5" />
                  {env.originalHostNameBackup ? t.restoreTo(env.originalHostNameBackup) : t.restoreOriginal}
                </button>
              )}
            </div>
          </div>

          {/* Card 2: SDK Token & BLE Control */}
          <div className="surface-card flex flex-1 flex-col p-4">
            <div className="mb-3 flex items-center justify-between">
              <div className="flex items-center gap-2">
                <ShieldCheck className="h-4 w-4" style={{ color: 'var(--text-secondary)' }} />
                <h2 className="text-sm font-semibold">{t.pairCardTitle}</h2>
              </div>
              <button
                type="button"
                onClick={() =>
                  void desktopBridge
                    .invoke('system.openUrl', { url: SDK_TOKEN_URL })
                    .catch(() => window.open(SDK_TOKEN_URL, '_blank'))
                }
                className="flex items-center gap-1 text-xs font-medium"
                style={{ color: 'var(--accent)' }}
              >
                {t.getSdkToken}
                <ExternalLink className="h-3 w-3" />
              </button>
            </div>

            <label
              htmlFor="sdk-token-input"
              className="mb-1.5 text-xs font-medium"
              style={{ color: 'var(--text-secondary)' }}
            >
              {t.sdkTokenLabel}
            </label>
            <div className="relative">
              <input
                id="sdk-token-input"
                type={showToken ? 'text' : 'password'}
                value={sdkToken}
                onChange={(e) => setSdkToken(e.target.value)}
                disabled={isPairingActive}
                placeholder={t.sdkTokenPlaceholder}
                autoComplete="off"
                spellCheck={false}
                className="input-field font-mono-num w-full py-2 pl-3 pr-9 text-xs"
              />
              <button
                type="button"
                onClick={() => setShowToken((v) => !v)}
                aria-label={showToken ? t.hideToken : t.showToken}
                className="absolute right-2 top-1/2 -translate-y-1/2 p-1"
                style={{ color: 'var(--text-secondary)' }}
              >
                {showToken ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
              </button>
            </div>

            <div className="mt-4">
              {!isPairingActive ? (
                <button
                  type="button"
                  disabled={busyAction || !env?.readyForNativePairing}
                  onClick={() => void handleStartPairing()}
                  className="btn-primary flex w-full items-center justify-center gap-2 px-4 py-2.5 text-sm"
                >
                  <Play className="h-4 w-4" />
                  {t.startPairing}
                </button>
              ) : (
                <button
                  type="button"
                  disabled={busyAction}
                  onClick={() => void handleStopPairing()}
                  className="btn-danger-soft flex w-full items-center justify-center gap-2 px-4 py-2.5 text-sm"
                >
                  <Square className="h-4 w-4" />
                  {t.stopPairing}
                </button>
              )}
            </div>

            <div
              className="mt-4 rounded-lg p-3 text-xs leading-relaxed"
              style={{ backgroundColor: 'var(--bg-subtle)', color: 'var(--text-secondary)' }}
            >
              <div className="mb-1 font-medium" style={{ color: 'var(--text-primary)' }}>
                {t.prereqTitle}
              </div>
              <ul className="m-0 list-disc space-y-1 pl-4">
                <li>
                  {t.prereq1Before} <span className="font-mono-num font-medium">21.0.0.28.138</span> {t.prereq1After}
                </li>
                <li>{t.prereq2}</li>
                <li>{t.prereq3}</li>
              </ul>
            </div>
          </div>
        </section>

        {/* Right Column: Dotted Workbench Canvas + Diagnostics Tabs */}
        <section className="flex min-h-0 flex-col gap-4">
          {/* Primary Canvas Card */}
          <div className="surface-card flex min-h-[340px] flex-col overflow-hidden">
            <div
              className="flex items-center justify-between px-4 py-3"
              style={{ borderBottom: '1px solid var(--border-default)' }}
            >
              <div className="flex items-center gap-2">
                <QrCode className="h-4 w-4" style={{ color: 'var(--text-secondary)' }} />
                <span className="text-sm font-semibold">
                  {status.phase === 'completed'
                    ? t.canvasTitleCompleted
                    : isPairingActive
                    ? t.canvasTitleActive
                    : t.canvasTitleIdle}
                </span>
              </div>
              <div className="flex items-center gap-2 text-xs" style={{ color: 'var(--text-secondary)' }}>
                {status.negotiatedMtu > 0 && (
                  <span className="font-mono-num rounded px-1.5 py-0.5" style={{ backgroundColor: 'var(--bg-subtle)' }}>
                    MTU {status.negotiatedMtu}
                  </span>
                )}
                {status.nodeId && (
                  <span className="font-mono-num rounded px-1.5 py-0.5" style={{ backgroundColor: 'var(--bg-subtle)' }}>
                    {status.nodeId}
                  </span>
                )}
              </div>
            </div>

            <div className="dot-canvas flex flex-1 items-center justify-center p-5">
              {status.phase === 'completed' && qrDataUrl ? (
                <div className="surface-card flex w-full max-w-[660px] flex-col items-center gap-5 p-5 sm:flex-row sm:items-start">
                  <button
                    type="button"
                    onClick={() => qrDialogRef.current?.showModal()}
                    title={t.qrZoomTitle}
                    className="group relative shrink-0 cursor-pointer rounded-xl bg-white p-2.5 shadow-sm transition-transform hover:scale-[1.01]"
                    style={{ border: '1px solid #e2e8f0' }}
                  >
                    <img
                      src={qrDataUrl}
                      alt={t.qrAlt}
                      className="block h-[268px] w-[268px]"
                      style={{ imageRendering: 'pixelated' }}
                    />
                  </button>
                  <div className="flex min-w-0 flex-1 flex-col gap-3">
                    <div>
                      <div className="flex items-center gap-1.5 text-sm font-semibold" style={{ color: 'var(--ok-fg)' }}>
                        <CheckCircle2 className="h-4 w-4" />
                        {t.verifiedOk}
                      </div>
                      <p className="mt-1 text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                        {t.scanHintBefore} <strong>MuseBridge</strong> {t.scanHintAfter}
                      </p>
                    </div>

                    <div
                      className="space-y-1.5 rounded-lg p-3 text-xs"
                      style={{ backgroundColor: 'var(--bg-subtle)' }}
                    >
                      <div className="flex items-center justify-between gap-3">
                        <span className="shrink-0 whitespace-nowrap" style={{ color: 'var(--text-secondary)' }}>
                          {t.deviceId}
                        </span>
                        <span className="font-mono-num truncate font-medium">{status.nodeId}</span>
                      </div>
                      <div className="flex items-center justify-between gap-3">
                        <span className="shrink-0 whitespace-nowrap" style={{ color: 'var(--text-secondary)' }}>
                          {t.linkedVm}
                        </span>
                        <span className="font-mono-num truncate font-medium" title={status.vmName ?? ''}>
                          {status.vmName}
                        </span>
                      </div>
                    </div>

                    <div className="flex flex-wrap gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => qrDialogRef.current?.showModal()}
                        className="btn-primary flex items-center gap-1.5 px-3 py-1.5 text-xs"
                      >
                        <Maximize2 className="h-3.5 w-3.5" />
                        {t.enlargeQr}
                      </button>
                      <button
                        type="button"
                        onClick={() => void handleExportJson()}
                        className="btn-secondary flex items-center gap-1.5 px-3 py-1.5 text-xs"
                      >
                        <Download className="h-3.5 w-3.5" />
                        {t.exportJson}
                      </button>
                      <button
                        type="button"
                        onClick={() => void handleClearSecret()}
                        className="btn-danger-soft flex items-center gap-1.5 px-3 py-1.5 text-xs"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                        {t.clearSecret}
                      </button>
                    </div>

                    <p className="text-[11px]" style={{ color: 'var(--text-muted)' }}>
                      {t.qrSecurityNote}
                    </p>
                  </div>
                </div>
              ) : isPairingActive || status.phase === 'error' ? (
                <div className="surface-card w-full max-w-[520px] p-5">
                  <div className="mb-4 flex items-center gap-2.5">
                    {status.phase === 'error' ? (
                      <AlertTriangle className="h-5 w-5 shrink-0" style={{ color: 'var(--danger-fg)' }} />
                    ) : (
                      <Loader2 className="h-5 w-5 shrink-0 animate-spin" style={{ color: 'var(--accent)' }} />
                    )}
                    <div className="min-w-0">
                      <div className="text-sm font-semibold">{status.currentStepLabel}</div>
                      {status.errorMessage && (
                        <div className="mt-0.5 text-xs" style={{ color: 'var(--danger-fg)' }}>
                          {status.errorMessage}
                        </div>
                      )}
                    </div>
                  </div>

                  <ol className="m-0 list-none space-y-2 p-0">
                    {t.steps.map((label, idx) => {
                      const stepNo = idx + 1;
                      const done = status.completedSteps >= stepNo;
                      const active = status.phase !== 'error' && status.completedSteps === idx;
                      return (
                        <li
                          key={label}
                          className="flex items-center gap-2.5 rounded-lg px-3 py-2 text-xs"
                          style={{
                            backgroundColor: active ? 'var(--accent-soft)' : 'var(--bg-subtle)',
                            color: done || active ? 'var(--text-primary)' : 'var(--text-secondary)',
                          }}
                        >
                          <span
                            className="font-mono-num flex h-5 w-5 shrink-0 items-center justify-center rounded-full text-[11px] font-semibold"
                            style={{
                              backgroundColor: done
                                ? 'var(--ok-fg)'
                                : active
                                ? 'var(--accent)'
                                : 'var(--border-strong)',
                              color: '#ffffff',
                            }}
                          >
                            {done ? '✓' : stepNo}
                          </span>
                          <span className={active ? 'font-medium' : ''}>{label}</span>
                        </li>
                      );
                    })}
                  </ol>
                </div>
              ) : (
                <div className="grid w-full max-w-[560px] grid-cols-1 gap-3 sm:grid-cols-3">
                  {t.stepCards.map((c) => (
                    <StepCard key={c.step} step={c.step} title={c.title} desc={c.desc} />
                  ))}
                </div>
              )}
            </div>
          </div>

          {/* Bottom Tabbed Panel: Logs & Hardware Diagnostics */}
          <div className="surface-card flex min-h-[210px] flex-1 flex-col overflow-hidden">
            <div
              className="flex items-center justify-between px-4"
              style={{ borderBottom: '1px solid var(--border-default)' }}
            >
              <div className="flex items-center gap-5">
                <TabButton
                  active={activeTab === 'logs'}
                  onClick={() => setActiveTab('logs')}
                  icon={<Terminal className="h-3.5 w-3.5" />}
                  label={t.logsTab(visibleLogs.length)}
                />
                <TabButton
                  active={activeTab === 'diag'}
                  onClick={() => setActiveTab('diag')}
                  icon={<Cpu className="h-3.5 w-3.5" />}
                  label={t.diagTab}
                />
              </div>

              {activeTab === 'logs' && (
                <label className="flex cursor-pointer items-center gap-1.5 text-xs" style={{ color: 'var(--text-secondary)' }}>
                  <input
                    type="checkbox"
                    checked={showRawLogs}
                    onChange={(e) => setShowRawLogs(e.target.checked)}
                  />
                  {t.showRawFrames}
                </label>
              )}
            </div>

            <div className="flex-1 overflow-auto p-3.5">
              {activeTab === 'logs' ? (
                visibleLogs.length === 0 ? (
                  <div className="flex h-full items-center justify-center text-xs" style={{ color: 'var(--text-muted)' }}>
                    {t.noLogsYet}
                  </div>
                ) : (
                  <div className="font-mono-num space-y-1 text-xs">
                    {visibleLogs.map((l, i) => (
                      <div key={`${l.timestamp}-${i}`} className="flex gap-2 leading-5">
                        <span style={{ color: 'var(--text-muted)' }}>{l.timestamp}</span>
                        <span
                          className="w-12 shrink-0 uppercase"
                          style={{
                            color:
                              l.level === 'ok'
                                ? 'var(--ok-fg)'
                                : l.level === 'warn'
                                ? 'var(--warn-fg)'
                                : l.level === 'error'
                                ? 'var(--danger-fg)'
                                : 'var(--accent)',
                          }}
                        >
                          [{l.step}]
                        </span>
                        <span style={{ color: l.isRawFrame ? 'var(--text-secondary)' : 'var(--text-primary)' }}>
                          {l.message}
                        </span>
                      </div>
                    ))}
                  </div>
                )
              ) : (
                <div className="grid grid-cols-1 gap-x-8 gap-y-2 text-xs sm:grid-cols-2">
                  <DiagRow k={t.diagOs} v={env?.osVersion ?? '—'} />
                  <DiagRow k={t.diagMac} v={env?.bluetoothAddress ?? '—'} mono />
                  <DiagRow k={t.diagRadio} v={env?.radioState ?? '—'} />
                  <DiagRow k={t.diagLe} v={env?.isLowEnergySupported ? t.yes : t.no} />
                  <DiagRow k={t.diagPeripheral} v={env?.isPeripheralRoleSupported ? t.yes : t.no} />
                  <DiagRow k={t.diagExtAdv} v={env?.isExtendedAdvertisingSupported ? t.yes : t.no} />
                  <DiagRow k={t.diagMaxAdv} v={env ? t.diagBytes(env.maxAdvertisementDataLength) : '—'} mono />
                  <DiagRow k={t.diagBackup} v={env?.originalHostNameBackup ?? t.none} mono />
                </div>
              )}
            </div>
          </div>
        </section>
      </main>

      {/* Native <dialog> for Hostname Switch / Restore Confirmation */}
      <dialog
        ref={hostDialogRef}
        className="app-dialog"
        aria-labelledby="host-dialog-title"
        onClose={() => void handleHostDialogClose()}
      >
        <div className="p-5">
          <h1 id="host-dialog-title" className="text-base font-semibold">
            {hostDialogMode === 'switch' ? t.hostSwitchTitle : t.hostRestoreTitle}
          </h1>
          <p className="mt-2 text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
            {hostDialogMode === 'switch' ? t.hostSwitchDesc(env?.machineName ?? '') : t.hostRestoreDesc}
          </p>

          {hostDialogMode === 'restore' && !env?.originalHostNameBackup && (
            <div className="mt-3">
              <label htmlFor="restore-name-input" className="mb-1 block text-xs font-medium">
                {t.customRestoreLabel}
              </label>
              <input
                id="restore-name-input"
                type="text"
                value={customRestoreName}
                onChange={(e) => setCustomRestoreName(e.target.value)}
                placeholder={t.customRestorePlaceholder}
                className="input-field font-mono-num w-full px-3 py-2 text-xs"
              />
            </div>
          )}

          <form method="dialog" className="mt-5 flex justify-end gap-2">
            <button type="submit" value="cancel" autoFocus className="btn-secondary px-4 py-2 text-xs">
              {t.cancel}
            </button>
            <button type="submit" value="confirm" className="btn-primary px-4 py-2 text-xs">
              {hostDialogMode === 'switch' ? t.confirmSwitch : t.confirmRestore}
            </button>
          </form>
        </div>
      </dialog>

      {/* Native <dialog> for Quick Help */}
      <dialog
        ref={helpDialogRef}
        className="app-dialog"
        aria-labelledby="help-dialog-title"
        onClose={() => {
          if (helpDialogRef.current) helpDialogRef.current.returnValue = '';
        }}
      >
        <div className="p-5">
          <h1 id="help-dialog-title" className="text-base font-semibold">
            {t.helpTitle}
          </h1>
          <ol className="mt-3 space-y-2 pl-4 text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
            {t.helpItems.map((item) => (
              <li key={item.lead}>
                <strong>{item.lead}</strong>
                {item.body}
              </li>
            ))}
          </ol>
          <form method="dialog" className="mt-5 flex justify-end">
            <button type="submit" value="close" autoFocus className="btn-primary px-4 py-2 text-xs">
              {t.gotIt}
            </button>
          </form>
        </div>
      </dialog>

      {/* Enlarged QR Code Dialog */}
      <dialog
        ref={qrDialogRef}
        className="app-dialog w-[520px] max-w-[94vw]"
        aria-labelledby="qr-dialog-title"
        onClose={() => {
          if (qrDialogRef.current) qrDialogRef.current.returnValue = '';
        }}
      >
        <div className="flex flex-col items-center p-6">
          <h3 id="qr-dialog-title" className="text-base font-semibold">
            {t.qrDialogTitle(status.nodeId ?? 'MuseBridge')}
          </h3>
          <p className="mt-1 text-xs" style={{ color: 'var(--text-secondary)' }}>
            {t.qrDialogDesc}
          </p>
          {qrDataUrl && (
            <div className="mt-4 rounded-xl bg-white p-4" style={{ border: '1px solid #e2e8f0' }}>
              <img
                src={qrDataUrl}
                alt={t.qrZoomAlt}
                className="block h-[420px] w-[420px]"
                style={{ imageRendering: 'pixelated' }}
              />
            </div>
          )}
          <form method="dialog" className="mt-5 flex w-full justify-end">
            <button type="submit" value="close" autoFocus className="btn-primary px-4 py-2 text-xs">
              {t.close}
            </button>
          </form>
        </div>
      </dialog>
    </div>
  );
}

function StatusPill({ ok, warn, label }: { ok?: boolean; warn?: boolean; label: string }) {
  const style = ok
    ? { backgroundColor: 'var(--ok-bg)', color: 'var(--ok-fg)', border: '1px solid var(--ok-border)' }
    : warn
    ? { backgroundColor: 'var(--warn-bg)', color: 'var(--warn-fg)', border: '1px solid var(--warn-border)' }
    : { backgroundColor: 'var(--danger-bg)', color: 'var(--danger-fg)', border: '1px solid var(--danger-border)' };

  return (
    <span className="inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 font-medium" style={style}>
      {ok ? <CheckCircle2 className="h-3.5 w-3.5" /> : <AlertTriangle className="h-3.5 w-3.5" />}
      {label}
    </span>
  );
}

function StepCard({ step, title, desc }: { step: string; title: string; desc: string }) {
  return (
    <div className="surface-card p-4">
      <div
        className="font-mono-num mb-2 inline-flex h-6 w-6 items-center justify-center rounded-md text-xs font-semibold"
        style={{ backgroundColor: 'var(--accent-soft)', color: 'var(--accent)' }}
      >
        {step}
      </div>
      <div className="text-xs font-semibold">{title}</div>
      <p className="mt-1 text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
        {desc}
      </p>
    </div>
  );
}

function TabButton({
  active,
  onClick,
  icon,
  label,
}: {
  active: boolean;
  onClick: () => void;
  icon: React.ReactNode;
  label: string;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="flex items-center gap-1.5 border-b-2 py-2.5 text-xs font-medium transition-colors"
      style={{
        borderColor: active ? 'var(--accent)' : 'transparent',
        color: active ? 'var(--text-primary)' : 'var(--text-secondary)',
      }}
    >
      {icon}
      {label}
    </button>
  );
}

function DiagRow({ k, v, mono }: { k: string; v: string; mono?: boolean }) {
  return (
    <div
      className="flex items-center justify-between gap-4 py-1.5"
      style={{ borderBottom: '1px solid var(--border-default)' }}
    >
      <span style={{ color: 'var(--text-secondary)' }}>{k}</span>
      <span className={`truncate font-medium ${mono ? 'font-mono-num' : ''}`} title={v}>
        {v}
      </span>
    </div>
  );
}
