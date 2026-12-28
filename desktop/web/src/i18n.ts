export type Lang = 'zh' | 'en';

export interface DesktopStrings {
  subtitle: string;
  recheck: string;
  help: string;
  switchToLight: string;
  switchToDark: string;
  switchLangLabel: string;
  btOn: string;
  btState: (state: string) => string;
  btChecking: string;
  peripheralOk: string;
  peripheralNo: string;
  hostLabel: (name: string, ok: boolean) => string;
  hostChecking: string;
  browserPreview: string;
  close: string;

  hostCardTitle: string;
  hostCardDescBefore: string;
  hostCardDescAfter: string;
  backupHostLabel: string;
  switchToMgWin: string;
  restoreTo: (name: string) => string;
  restoreOriginal: string;

  pairCardTitle: string;
  getSdkToken: string;
  sdkTokenLabel: string;
  sdkTokenPlaceholder: string;
  hideToken: string;
  showToken: string;
  startPairing: string;
  stopPairing: string;
  prereqTitle: string;
  prereq1Before: string;
  prereq1After: string;
  prereq2: string;
  prereq3: string;

  canvasTitleCompleted: string;
  canvasTitleActive: string;
  canvasTitleIdle: string;
  qrAlt: string;
  qrZoomAlt: string;
  qrZoomTitle: string;
  verifiedOk: string;
  scanHintBefore: string;
  scanHintAfter: string;
  deviceId: string;
  linkedVm: string;
  enlargeQr: string;
  exportJson: string;
  clearSecret: string;
  qrSecurityNote: string;

  steps: string[];
  stepCards: Array<{ step: string; title: string; desc: string }>;

  logsTab: (count: number) => string;
  diagTab: string;
  showRawFrames: string;
  noLogsYet: string;

  diagOs: string;
  diagMac: string;
  diagRadio: string;
  diagLe: string;
  diagPeripheral: string;
  diagExtAdv: string;
  diagMaxAdv: string;
  diagBytes: (n: number) => string;
  diagBackup: string;
  yes: string;
  no: string;
  none: string;

  hostSwitchTitle: string;
  hostRestoreTitle: string;
  hostSwitchDesc: (current: string) => string;
  hostRestoreDesc: string;
  customRestoreLabel: string;
  customRestorePlaceholder: string;
  cancel: string;
  confirmSwitch: string;
  confirmRestore: string;

  helpTitle: string;
  helpItems: Array<{ lead: string; body: string }>;
  gotIt: string;

  qrDialogTitle: (nodeId: string) => string;
  qrDialogDesc: string;

  bannerInvalidToken: string;
  bannerExported: (path: string) => string;
  bannerCleared: string;
}

export const STRINGS: Record<Lang, DesktopStrings> = {
  zh: {
    subtitle: 'Windows 无线配对工作台',
    recheck: '重新体检',
    help: '使用说明',
    switchToLight: '切换到浅色模式',
    switchToDark: '切换到深色模式',
    switchLangLabel: 'Switch to English',
    btOn: '蓝牙状态：已开启',
    btState: (s) => `蓝牙状态：${s}`,
    btChecking: '检测蓝牙中…',
    peripheralOk: 'BLE 外设广播：支持',
    peripheralNo: 'BLE 外设广播：未就绪',
    hostLabel: (name, ok) => `当前电脑名：${name}${ok ? '（可被扫描）' : '（建议临时改为 MG-WIN）'}`,
    hostChecking: '检测主机名…',
    browserPreview: '浏览器静态预览模式',
    close: '关闭',

    hostCardTitle: '电脑名称准备',
    hostCardDescBefore: 'Windows 原生蓝牙广播名绑定系统电脑名。首次配对需临时改为',
    hostCardDescAfter: '并重启一次，手机扫码上线后可随时改回原名。',
    backupHostLabel: '已备份原电脑名',
    switchToMgWin: '一键改为 MG-WIN',
    restoreTo: (name) => `恢复为 ${name}`,
    restoreOriginal: '恢复原电脑名',

    pairCardTitle: '无线蓝牙配对',
    getSdkToken: '获取 SDK Token',
    sdkTokenLabel: 'Muse SDK Token（仅驻留内存，不会写入磁盘）',
    sdkTokenPlaceholder: '粘贴 mgst_ 开头的密钥…',
    hideToken: '隐藏密钥',
    showToken: '显示密钥',
    startPairing: '开始无线蓝牙配对',
    stopPairing: '停止广播',
    prereqTitle: '配对前确认（Android 14+ 必看）',
    prereq1Before: '手机上的官方 Muse App 需为',
    prereq1After: '及以上版本',
    prereq2: '在官方 Muse App 设置中开启开发者模式 / 允许社区设备',
    prereq3: '全程无需连接数据线，也无需开启手机 USB 调试',

    canvasTitleCompleted: '配对完成 · 扫码导入手机',
    canvasTitleActive: '实时配对进度',
    canvasTitleIdle: '无线配对画布',
    qrAlt: 'Muse 配对凭证二维码',
    qrZoomAlt: '放大版 Muse 配对凭证二维码',
    qrZoomTitle: '点击放大二维码方便手机扫码',
    verifiedOk: 'Muse 云端验真通过',
    scanHintBefore: '打开手机上的',
    scanHintAfter: '（或 MuseDive），扫描左侧二维码即可直接上线；距离较远时可点击放大。',
    deviceId: '设备标识',
    linkedVm: '关联 VM',
    enlargeQr: '放大二维码',
    exportJson: '导出 JSON 备份',
    clearSecret: '清除内存凭证',
    qrSecurityNote: '此二维码仅保存在内存中，包含设备登录凭据，请勿截屏外传；关闭软件即自动销毁。',

    steps: [
      '启动无线蓝牙广播（MG-WIN）',
      '官方 Muse App 扫描并建立连接',
      '交换设备信息与 P-256 密钥协商',
      '回传加密 SDK Token 完成身份确认',
      '响应 Wi-Fi 步骤（手机点 Use current connection）',
      '接收配对凭证并经 Muse 云端验真',
    ],
    stepCards: [
      { step: '1', title: '准备名称与密钥', desc: '确认电脑名为 MG-WIN，粘贴你的 mgst_ SDK Token。' },
      { step: '2', title: '官方 Muse 扫描', desc: '点击开始广播，在手机 Muse App 选择 MG-WIN 并点 Use current connection。' },
      { step: '3', title: '扫码上线手机', desc: '云端验真后此处显示二维码，用 MuseBridge 安卓端一扫即连。' },
    ],

    logsTab: (n) => `实时协议日志 (${n})`,
    diagTab: '蓝牙硬件诊断',
    showRawFrames: '显示底层帧',
    noLogsYet: '尚未产生配对日志。点击左侧「开始无线蓝牙配对」后此处会实时显示每一步状态。',

    diagOs: '系统版本',
    diagMac: '蓝牙 MAC 地址',
    diagRadio: '蓝牙开关',
    diagLe: '支持 BLE 低功耗',
    diagPeripheral: '支持 BLE 外设模式',
    diagExtAdv: '支持扩展广播',
    diagMaxAdv: '最大广播载荷',
    diagBytes: (n) => `${n} 字节`,
    diagBackup: '原始主机名备份',
    yes: '是',
    no: '否',
    none: '无',

    hostSwitchTitle: '确认临时将电脑名改为 MG-WIN？',
    hostRestoreTitle: '确认恢复原电脑名？',
    hostSwitchDesc: (cur) =>
      `系统将弹出一次管理员权限确认（UAC），自动备份当前电脑名「${cur}」并修改为 MG-WIN。修改后需要手动重启一次电脑，蓝牙广播名即生效。`,
    hostRestoreDesc: '恢复电脑名将请求一次管理员权限，并在下次重启后生效。恢复原名不会影响已经配对成功的手机。',
    customRestoreLabel: '输入要恢复的电脑名（1-15 位字母、数字或短横线）',
    customRestorePlaceholder: '例如 DESKTOP-MYPC',
    cancel: '取消',
    confirmSwitch: '继续修改',
    confirmRestore: '确认恢复',

    helpTitle: 'Windows 无线首次配对说明',
    helpItems: [
      {
        lead: '电脑改名一次：',
        body: '若当前电脑名不是 MG- 开头，点左侧「一键改为 MG-WIN」并重启电脑（原名自动备份）。',
      },
      {
        lead: '手机更新 Muse App：',
        body: 'Android 14+ 手机请将官方 Muse App 升级至 21.0.0.28.138 或更高版本，并打开设置里的开发者模式 / 允许社区设备。',
      },
      {
        lead: '无线配对与扫码：',
        body: '粘贴 mgst_ SDK Token 点「开始无线蓝牙配对」，在官方 Muse App 选中 MG-WIN 并选「Use current connection」。约 10 秒后工作台弹出二维码，用安卓端扫码即完成上线。',
      },
      {
        lead: '还原电脑名：',
        body: '扫码上线后即可在左侧一键恢复原电脑名，后续日常使用不再需要本软件或电脑蓝牙。',
      },
    ],
    gotIt: '知道了',

    qrDialogTitle: (id) => `高清配对二维码（${id}）`,
    qrDialogDesc: '请用手机端 MuseBridge「扫一扫配对二维码」对准下方扫码',

    bannerInvalidToken: '请先粘贴完整的 Muse SDK Token（以 mgst_ 开头）。',
    bannerExported: (p) => `已导出配对文件至：${p}（导入手机后建议立即删除）。`,
    bannerCleared: '内存中的配对凭证已清除。',
  },
  en: {
    subtitle: 'Windows Wireless Pairing Workbench',
    recheck: 'Recheck',
    help: 'Guide',
    switchToLight: 'Switch to Light Mode',
    switchToDark: 'Switch to Dark Mode',
    switchLangLabel: '切换为中文',
    btOn: 'Bluetooth: On',
    btState: (s) => `Bluetooth: ${s}`,
    btChecking: 'Checking Bluetooth…',
    peripheralOk: 'BLE Peripheral: Ready',
    peripheralNo: 'BLE Peripheral: Unavailable',
    hostLabel: (name, ok) => `PC Name: ${name}${ok ? ' (Discoverable)' : ' (Switch to MG-WIN)'}`,
    hostChecking: 'Checking PC name…',
    browserPreview: 'Browser Preview Mode',
    close: 'Close',

    hostCardTitle: 'PC Hostname Setup',
    hostCardDescBefore: 'Windows native BLE advertises your PC hostname. Temporarily rename to',
    hostCardDescAfter: 'and reboot once for initial discovery; restore anytime after your phone is online.',
    backupHostLabel: 'Backed-up PC Name',
    switchToMgWin: 'Switch to MG-WIN',
    restoreTo: (name) => `Restore ${name}`,
    restoreOriginal: 'Restore Original Name',

    pairCardTitle: 'Wireless BLE Pairing',
    getSdkToken: 'Get SDK Token',
    sdkTokenLabel: 'Muse SDK Token (memory-only, never saved to disk)',
    sdkTokenPlaceholder: 'Paste mgst_ token…',
    hideToken: 'Hide token',
    showToken: 'Show token',
    startPairing: 'Start Wireless Pairing',
    stopPairing: 'Stop Advertising',
    prereqTitle: 'Before Pairing (Android 14+)',
    prereq1Before: 'Official Muse App must be version',
    prereq1After: 'or newer',
    prereq2: 'Enable Developer Mode / Community Gadgets in the Muse App settings',
    prereq3: 'No USB cable, no ADB driver, and no USB debugging required',

    canvasTitleCompleted: 'Paired · Scan to Import on Phone',
    canvasTitleActive: 'Live Pairing Progress',
    canvasTitleIdle: 'Wireless Pairing Canvas',
    qrAlt: 'Muse pairing credentials QR code',
    qrZoomAlt: 'Enlarged Muse pairing credentials QR code',
    qrZoomTitle: 'Click to enlarge QR code for easier scanning',
    verifiedOk: 'Verified with Muse Cloud',
    scanHintBefore: 'Open',
    scanHintAfter: '(or MuseDive) on Android and scan the QR code to go online. Click to enlarge if needed.',
    deviceId: 'Node ID',
    linkedVm: 'Linked VM',
    enlargeQr: 'Enlarge QR',
    exportJson: 'Export JSON',
    clearSecret: 'Clear Memory',
    qrSecurityNote: 'Stored in memory only and contains device login tokens. Do not share screenshots; closing clears it.',

    steps: [
      'Start native BLE advertising (MG-WIN)',
      'Official Muse App discovers and connects',
      'Exchange device info & P-256 ECDH handshake',
      'Send encrypted SDK token for confirmation',
      'Handle Wi-Fi step (tap Use current connection on phone)',
      'Receive credentials & verify with Muse Cloud',
    ],
    stepCards: [
      { step: '1', title: 'Name & Token', desc: 'Ensure PC name is MG-WIN and paste your mgst_ SDK Token.' },
      { step: '2', title: 'Scan in Muse App', desc: 'Start advertising, pick MG-WIN in Muse App, and tap Use current connection.' },
      { step: '3', title: 'Scan QR on Android', desc: 'Once verified, scan the QR code in MuseBridge Android to go online.' },
    ],

    logsTab: (n) => `Live Protocol Log (${n})`,
    diagTab: 'Bluetooth Diagnostics',
    showRawFrames: 'Raw frames',
    noLogsYet: 'No pairing logs yet. Click "Start Wireless Pairing" on the left to begin.',

    diagOs: 'OS Version',
    diagMac: 'Bluetooth MAC',
    diagRadio: 'Radio State',
    diagLe: 'BLE Low Energy',
    diagPeripheral: 'BLE Peripheral Role',
    diagExtAdv: 'Extended Advertising',
    diagMaxAdv: 'Max Adv Payload',
    diagBytes: (n) => `${n} bytes`,
    diagBackup: 'Hostname Backup',
    yes: 'Yes',
    no: 'No',
    none: 'None',

    hostSwitchTitle: 'Temporarily rename PC to MG-WIN?',
    hostRestoreTitle: 'Restore original PC name?',
    hostSwitchDesc: (cur) =>
      `Windows will ask for administrator permission (UAC), back up "${cur}", and rename this PC to MG-WIN. Reboot once for BLE discovery to take effect.`,
    hostRestoreDesc:
      'Restoring your PC name asks for administrator permission and applies after the next reboot. Already paired phones stay online.',
    customRestoreLabel: 'Enter hostname to restore (1–15 letters, digits, or hyphens)',
    customRestorePlaceholder: 'e.g. DESKTOP-MYPC',
    cancel: 'Cancel',
    confirmSwitch: 'Rename Now',
    confirmRestore: 'Restore Now',

    helpTitle: 'Windows Wireless Pairing Guide',
    helpItems: [
      {
        lead: '1. Rename PC once: ',
        body: 'If your PC name does not start with MG-, click "Switch to MG-WIN" and reboot once (original name is backed up).',
      },
      {
        lead: '2. Update Muse App: ',
        body: 'On Android 14+, update the official Muse App to 21.0.0.28.138+ and enable Developer Mode / Community Gadgets.',
      },
      {
        lead: '3. Pair & Scan: ',
        body: 'Paste your mgst_ SDK Token, click "Start Wireless Pairing", pick MG-WIN in Muse App, and tap "Use current connection". Scan the QR code with MuseBridge Android.',
      },
      {
        lead: '4. Restore PC name: ',
        body: 'Once online, restore your original PC name anytime—daily use does not require this app or PC Bluetooth.',
      },
    ],
    gotIt: 'Got it',

    qrDialogTitle: (id) => `High-Contrast Pairing QR (${id})`,
    qrDialogDesc: 'Point MuseBridge Android "Scan Pairing QR" at the code below',

    bannerInvalidToken: 'Please paste a valid Muse SDK Token starting with mgst_.',
    bannerExported: (p) => `Exported pairing file to: ${p} (delete after importing to phone).`,
    bannerCleared: 'In-memory pairing credentials cleared.',
  },
};

export function detectInitialLang(): Lang {
  try {
    const saved = localStorage.getItem('musebridge-lang');
    if (saved === 'zh' || saved === 'en') return saved;
  } catch {
    // ignore
  }
  return navigator.language.toLowerCase().startsWith('zh') ? 'zh' : 'en';
}
