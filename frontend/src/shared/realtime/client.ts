import { useAuthStore } from '@/shared/auth/store';
import { getRealtimeAccessToken } from '@/shared/api/client';
import type {
  RealtimeEvent,
  EventHandler,
  Subscription,
  ConnectionState,
  RealtimeClientLike,
} from './types';
import { isAuthFailureClose } from './sharedWorkerProtocol';
import { SharedWorkerClient } from './sharedWorkerClient';
import { isServerSubscriptionChannel } from './channels';
import { refreshRealtimeSession } from '@/shared/auth/sessionRefresh';

function normalizeWsProtocol(protocol: string): string {
  if (protocol === 'https:') return 'wss:';
  if (protocol === 'http:') return 'ws:';
  return protocol;
}

type RealtimeEnv = { VITE_WS_URL?: string; VITE_WS_BASE?: string };

const defaultRealtimeEnv = import.meta.env as RealtimeEnv;

export function getConfiguredRealtimeBase(env: RealtimeEnv = defaultRealtimeEnv): string | undefined {
  return env.VITE_WS_URL?.trim() || env.VITE_WS_BASE?.trim() || undefined;
}

export function buildRealtimeUrl(base = getConfiguredRealtimeBase()): string {
  const currentHref = typeof window !== 'undefined' ? window.location.href : 'http://localhost/';
  const currentUrl = new URL(currentHref);
  const trimmedBase = base?.trim();

  let wsUrl: URL;
  if (trimmedBase) {
    const isAbsolute = /^[a-z]+:\/\//i.test(trimmedBase);
    wsUrl = new URL(isAbsolute ? trimmedBase : trimmedBase.startsWith('/') ? trimmedBase : `/${trimmedBase}`, currentUrl);
  } else {
    wsUrl = new URL(currentUrl.origin);
  }

  wsUrl.protocol = normalizeWsProtocol(wsUrl.protocol === ':' ? currentUrl.protocol : wsUrl.protocol);
  const normalizedPath = wsUrl.pathname.replace(/\/+$/, '');
  wsUrl.pathname = normalizedPath.endsWith('/ws') ? normalizedPath || '/ws' : `${normalizedPath || ''}/ws`;
  return wsUrl.toString();
}

export class RealtimeClient implements RealtimeClientLike {
  private url: string;
  private ws: WebSocket | null = null;
  private token: string | null = null;
  private subscribers = new Map<string, Set<EventHandler>>();
  private serverSubscribedChannels = new Set<string>();
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private reconnectAttempt = 0;
  private maxReconnectDelay = 30000;
  private _state: ConnectionState = 'disconnected';
  private stateListeners = new Set<(s: ConnectionState) => void>();
  private authRefreshInFlight = false;
  private lastCloseWasAuthFailure = false;

  private generation = 0;

  constructor(url: string, private readonly credentials?: () => Promise<string | null>) {
    this.url = url;
  }

  get state(): ConnectionState {
    return this._state;
  }

  onStateChange(listener: (s: ConnectionState) => void): () => void {
    this.stateListeners.add(listener);
    return () => this.stateListeners.delete(listener);
  }

  private setState(s: ConnectionState) {
    if (this._state === s) return;
    this._state = s;
    this.stateListeners.forEach((l) => l(s));
  }

  connect(token: string) {
    if (this.token === token && this._state !== 'disconnected') return;
    this.disconnect();
    this.token = token;
    this.reconnectAttempt = 0;
    this.lastCloseWasAuthFailure = false;
    this.doConnect();
  }

  disconnect(clearSubscriptions = false) {
    if (clearSubscriptions) {
      this.subscribers.clear();
      this.serverSubscribedChannels.clear();
    }
    this.generation++;
    this.setState('disconnected');
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    this.ws?.close();
    this.ws = null;
  }

  rebind(token: string) {
    // 官方 connect 已包含 token 变化时的断开重连；同 token 且已连接时为幂等。
    this.connect(token);
  }

  subscribe(channel: string, handler: EventHandler): Subscription {
    const isNewChannel = !this.subscribers.has(channel);
    if (!this.subscribers.has(channel)) {
      this.subscribers.set(channel, new Set());
    }
    this.subscribers.get(channel)!.add(handler);

    if (isNewChannel && isServerSubscriptionChannel(channel)) {
      this.sendServerSubscribe(channel);
    }

    return {
      channel,
      handler,
      unsubscribe: () => {
        const set = this.subscribers.get(channel);
        if (set) {
          set.delete(handler);
          if (set.size === 0) {
            this.subscribers.delete(channel);
            if (isServerSubscriptionChannel(channel)) {
              this.sendServerUnsubscribe(channel);
            }
          }
        }
      },
    };
  }

  private sendServerSubscribe(channel: string) {
    this.serverSubscribedChannels.add(channel);
    this.sendFrame({ type: 'subscribe', channel });
  }

  private sendServerUnsubscribe(channel: string) {
    this.serverSubscribedChannels.delete(channel);
    this.sendFrame({ type: 'unsubscribe', channel });
  }

  private sendFrame(frame: Record<string, unknown>) {
    if (this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(JSON.stringify(frame));
    }
  }

  private resubscribeAll() {
    for (const channel of this.serverSubscribedChannels) {
      this.sendFrame({ type: 'subscribe', channel });
    }
  }

  private doConnect() {
    const generation = ++this.generation;
    this.setState('connecting');
    if (this.credentials) {
      void this.credentials().then(token => {
        if (generation !== this.generation) return;
        if (!token) { this.disconnect(); return; }
        this.token = token;
        this.openSocket(generation);
      }).catch(() => {
        if (generation === this.generation) this.scheduleReconnect();
      });
    } else {
      this.openSocket(generation);
    }
  }

  private openSocket(generation: number) {
    const socket = new WebSocket(this.url);
    this.ws = socket;

    socket.onopen = () => {
      if (generation !== this.generation) return;
      this.ws!.send(JSON.stringify({ type: 'auth', token: this.token }));
      // 鉴权失败后的重连不能因握手成功清零退避，否则退化为每秒重连。
      if (!this.lastCloseWasAuthFailure) this.reconnectAttempt = 0;
      this.setState('connected');
      this.resubscribeAll();
    };

    socket.onmessage = (e: MessageEvent) => {
      if (generation !== this.generation) return;
      try {
        const event = JSON.parse(e.data) as RealtimeEvent;
        const handlers = this.subscribers.get(event.channel);
        if (handlers) {
          handlers.forEach((h) => h(event));
        }
      } catch { /* malformed message, skip */ }
    };

    socket.onclose = (event: CloseEvent) => {
      if (generation !== this.generation) return;
      if (this._state === 'disconnected') return;
      if (isAuthFailureClose(event.code, event.reason)) {
        this.lastCloseWasAuthFailure = true;
        // 由 refreshAuth 决定改绑、登出或退避重连，避免刷新未完成就用旧 token 重连。
        void this.refreshAuth();
        return;
      }
      this.lastCloseWasAuthFailure = false;
      this.scheduleReconnect();
    };

    socket.onerror = () => {
      if (generation !== this.generation) return;
      socket.close();
    };
  }

  // 服务端因 token 过期拒绝鉴权时刷新一次并改绑，避免拿着旧 token 无限重连。
  private async refreshAuth() {
    if (this.authRefreshInFlight) return;
    this.authRefreshInFlight = true;
    try {
      const result = await refreshRealtimeSession();
      if (result.kind === 'refreshed') {
        this.rebind(result.token);
      } else if (result.kind === 'expired') {
        this.disconnect();
      } else {
        this.scheduleReconnect();
      }
    } catch {
      this.scheduleReconnect();
    } finally {
      this.authRefreshInFlight = false;
    }
  }

  private scheduleReconnect() {
    this.setState('reconnecting');
    const delay = Math.min(1000 * Math.pow(2, this.reconnectAttempt), this.maxReconnectDelay);
    this.reconnectAttempt++;
    this.reconnectTimer = setTimeout(() => {
      this.doConnect();
    }, delay);
  }
}

let _instance: RealtimeClientLike | null = null;

export function getRealtimeClient(): RealtimeClientLike {
  if (!_instance) {
    _instance = createRealtimeClient();
    useAuthStore.subscribe((state, previous) => {
      if (state.accessToken === previous.accessToken && state.currentWorkspace?.id === previous.currentWorkspace?.id && state.user?.id === previous.user?.id) return;
      // No subscription survives logout or a workspace/identity switch.
      if (!state.accessToken || state.currentWorkspace?.id !== previous.currentWorkspace?.id
          || state.user?.id !== previous.user?.id) {
        _instance!.disconnect(true);
        return;
      }
      _instance!.connect(state.accessToken);
    });
  }
  return _instance;
}

// 仅在界面已请求过实时客户端时同步，避免登录页等无实时消费的场景新建连接。
export function syncRealtimeAuth(token: string) {
  _instance?.rebind(token);
}

export function disconnectRealtime() {
  _instance?.disconnect();
}

function createRealtimeClient(): RealtimeClientLike {
  if (typeof SharedWorker === 'undefined') {
    return new RealtimeClient(buildRealtimeUrl(), getRealtimeAccessToken);
  }
  try {
    return new SharedWorkerClient({
      buildUrl: () => buildRealtimeUrl(),
      createFallback: () => new RealtimeClient(buildRealtimeUrl(), getRealtimeAccessToken),
    });
  } catch {
    // worker 构造失败时保留每标签页一条连接的现有行为。
    return new RealtimeClient(buildRealtimeUrl(), getRealtimeAccessToken);
  }
}
