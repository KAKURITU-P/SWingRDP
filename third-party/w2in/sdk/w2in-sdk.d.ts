/**
 * W2IN Web SDK 0.1 (Beta) — TypeScript definitions.
 *
 * The runtime serves this SDK as `https://w2in.local/__w2in/sdk.js`; packages
 * should not bundle their own copy. Only the documented API below is stable.
 */

export as namespace W2IN;

export type ScanCode = number | string;
export type PointerButton = "left" | "right";
export type TransportState = "disconnected" | "connecting" | "connected";

export interface W2inErrorInfo {
  code: string;
  message: string;
  requestId?: number | string;
  permission?: string;
  detail?: string;
}

export type Ack =
  | { ok: true; error?: undefined }
  | { ok: false; error: W2inErrorInfo };

export interface DisplayConfig {
  uiLanguage: string;
  keyboardLayout: string;
  theme: string;
  cursorSpeed: number;
  scrollSpeed: number;
  naturalScroll: boolean;
  scrollInertia: boolean;
}

export interface Insets {
  top: number;
  right: number;
  bottom: number;
  left: number;
}

export interface Viewport {
  widthCss: number;
  heightCss: number;
  devicePixelRatio: number;
  densityDpi: number;
  orientation: string;
  displayId: number;
  insetsCss: Insets;
}

export interface PackageInfo {
  id: string;
  name: string;
  version: string;
  publisherId: string | null;
  publisherName: string | null;
  manifestSha256: string;
  packageSha256: string;
  signatureVerified: boolean;
  signerKeyId: string | null;
}

export interface PermissionDetail {
  id: string;
  required: boolean;
  reason: string | null;
  runtimeDescription: string;
  declared: true;
  supported: boolean;
  granted: boolean;
  revoked: boolean;
}

export interface SessionLimits {
  maxMessageBytes: number;
  maxHeldKeys: number;
  maxTextCodePoints: number;
  maxDelta: number;
  maxWheel: number;
  maxStorageValue: number;
  maxDocumentBytes: number;
  maxClipboardBytes: number;
  maxShareBytes: number;
  maxHapticMs: number;
}

export interface SessionReady {
  v: 1;
  type: "session.ready";
  sessionId: string;
  protocolVersion: 1;
  specVersion: string;
  package: PackageInfo;
  transport: { kind: string; state: TransportState };
  capabilities: string[];
  permissions: string[];
  requestedPermissions: string[];
  requiredPermissions: string[];
  optionalPermissions: string[];
  permissionDetails: PermissionDetail[];
  viewport: Viewport;
  limits: SessionLimits;
  client: { requestedCapabilities: string[] };
  display?: DisplayConfig;
}

export interface TransportStateEvent {
  v: 1;
  type: "transport.state";
  state: TransportState;
  kind?: string;
  detail?: string | null;
}

export interface InputReleasedEvent {
  v: 1;
  type: "input.released";
  reason: string;
  count: number;
  sent: number;
}

export type HapticEffect = "tick" | "tap" | "long-press" | "confirm" | "reject";

export interface DocumentOpenOptions {
  mimeTypes?: string[];
  timeoutMs?: number;
}

export interface DocumentSaveOptions {
  suggestedName?: string;
  mimeType?: string;
  timeoutMs?: number;
}

export interface DocumentResultEvent {
  v: 1;
  type: "document.result";
  requestId: number | string;
  action: "open" | "save";
  ok: boolean;
  cancelled: boolean;
  name?: string;
  mimeType?: string;
  text?: string;
  size?: number;
  error?: string;
}

export interface PermissionsChangedEvent {
  v: 1;
  type: "permissions.changed";
  permissions: string[];
  revoked: string[];
}

export interface StorageValueEvent {
  v: 1;
  type: "storage.value";
  requestId: number | string;
  key: string;
  value: string | null;
}

export interface StorageAckEvent {
  v: 1;
  type: "storage.ack";
  requestId: number | string;
  ok: boolean;
  key: string;
}

export interface W2inErrorEvent extends W2inErrorInfo {
  v: 1;
  type: "error";
}

export interface PongEvent {
  v: 1;
  type: "pong";
  t: number;
}

export interface W2inEvents {
  ready: SessionReady;
  session: SessionReady;
  config: DisplayConfig & { v: 1; type: "display.config" };
  transport: TransportStateEvent;
  viewport: Viewport & { v: 1; type: "viewport.changed" };
  permissions: PermissionsChangedEvent;
  capabilities: string[];
  released: InputReleasedEvent;
  storage: StorageValueEvent | StorageAckEvent;
  document: DocumentResultEvent;
  error: W2inErrorEvent;
  pong: PongEvent;
}

export interface W2inApi {
  readonly __sdk: true;
  readonly version: string;
  readonly codes: Readonly<Record<string, number>>;
  readonly ready: boolean;
  readonly session: SessionReady | null;
  readonly display: DisplayConfig | null;
  readonly transport: TransportState;
  readonly viewport: Viewport | null;
  readonly permissions: string[];
  readonly capabilities: string[];
  readonly heldModifiers: number[];

  isExtended(code: ScanCode): boolean;
  hasPermission(id: string): boolean;

  on<K extends keyof W2inEvents>(
    type: K,
    callback: (payload: W2inEvents[K]) => void,
  ): W2inApi;
  on(type: "*", callback: (type: string, payload: unknown) => void): W2inApi;
  off<K extends keyof W2inEvents>(
    type: K,
    callback?: (payload: W2inEvents[K]) => void,
  ): W2inApi;
  off(type: "*", callback?: (type: string, payload: unknown) => void): W2inApi;

  key: {
    /** `extended` overrides the SDK's default E0 table when provided. */
    down(code: ScanCode, extended?: boolean): Ack;
    up(code: ScanCode, extended?: boolean): Ack;
    tap(code: ScanCode, extended?: boolean): Ack;
    /** Press modifiers, tap `code`, release modifiers in reverse order. */
    chord(modifiers: ScanCode[], code: ScanCode): Ack;
  };

  text(value: string): Ack;

  pointer: {
    /**
     * Relative movement in W2IN pointer units, before host cursor sensitivity.
     * The SDK does not apply a device or transport scale factor.
     */
    move(dx: number, dy: number): Ack;
    button(button: PointerButton, down: boolean): Ack;
    click(button: PointerButton): Ack;
    scroll(dx: number, dy: number): Ack;
    wheel(dx: number, dy: number): Ack;
  };

  displayTouch(enabled: boolean): Ack;

  /** Release every held key and button; also called automatically on window blur. */
  releaseAll(): Ack;

  /** Release held input, send the legacy disconnect frame, and close the socket. */
  disconnect(): Ack;

  storage: {
    get(key: string): Promise<string | null>;
    set(key: string, value: string): Promise<true>;
  };

  document: {
    open(options?: DocumentOpenOptions): Promise<DocumentResultEvent>;
    save(text: string, options?: DocumentSaveOptions): Promise<DocumentResultEvent>;
  };

  haptic: {
    play(effect: HapticEffect): Ack;
  };

  clipboard: {
    write(text: string): Ack;
  };

  share: {
    text(text: string, subject?: string): Ack;
  };

  whenReady(): Promise<SessionReady>;
}

declare global {
  interface Window {
    W2IN: W2inApi;
    W2INNative?: {
      post(json: string): string;
      log?(message: string): void;
    };
  }
}

export const W2IN: W2inApi;
