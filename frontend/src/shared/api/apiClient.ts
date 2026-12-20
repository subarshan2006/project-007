import { appEnv } from '../config/env';

export interface FieldViolation {
  field: string;
  message: string;
}

export interface ProblemDetailPayload {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  errorCode?: string;
  correlationId?: string;
  timestamp?: string;
  retryAfterSeconds?: number;
  fieldErrors?: FieldViolation[];
}

export class ApiError extends Error {
  readonly status: number;
  readonly errorCode: string;
  readonly correlationId?: string;
  readonly fieldErrors: FieldViolation[];
  readonly retryAfterSeconds?: number;

  constructor(
    message: string,
    status: number,
    errorCode = 'API_ERROR',
    correlationId?: string,
    fieldErrors: FieldViolation[] = [],
    retryAfterSeconds?: number
  ) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.errorCode = errorCode;
    this.correlationId = correlationId;
    this.fieldErrors = fieldErrors;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

export interface SystemHealth {
  status: string;
  service: string;
  profile: string;
  utcTimestamp: string;
}

interface AuthTransportHooks {
  getAccessToken: () => string | null;
  tryRefreshSession: () => Promise<string | null>;
  onUnauthorized: () => void;
}

let transportHooks: AuthTransportHooks | null = null;
let workspaceModeProvider: (() => 'admin' | 'tutor') | null = null;

export function configureAuthTransport(hooks: AuthTransportHooks | null): void {
  transportHooks = hooks;
}

export function configureWorkspaceModeProvider(provider: (() => 'admin' | 'tutor') | null): void {
  workspaceModeProvider = provider;
}

function generateRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

export interface ApiRequestOptions extends RequestInit {
  skipAuth?: boolean;
  _retried?: boolean;
}

function buildRequestHeaders(init?: ApiRequestOptions, overrideToken?: string): Headers {
  const headers = new Headers(init?.headers);
  if (!headers.has('X-Request-Id')) {
    headers.set('X-Request-Id', generateRequestId());
  }
  if (init?.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (overrideToken) {
    headers.set('Authorization', `Bearer ${overrideToken}`);
  } else if (!init?.skipAuth && !headers.has('Authorization') && transportHooks) {
    const token = transportHooks.getAccessToken();
    if (token) {
      headers.set('Authorization', `Bearer ${token}`);
    }
  }
  if (!headers.has('X-Workspace-Mode') && workspaceModeProvider) {
    headers.set('X-Workspace-Mode', workspaceModeProvider().toUpperCase());
  }
  return headers;
}

async function performAuthorizedFetch(path: string, init?: ApiRequestOptions): Promise<Response> {
  const url = `${appEnv.apiBaseUrl}${path}`;
  const response = await fetch(url, { ...init, headers: buildRequestHeaders(init) });

  if (
    response.status === 401 &&
    !init?.skipAuth &&
    !init?._retried &&
    transportHooks
  ) {
    const nextToken = await transportHooks.tryRefreshSession();
    if (nextToken) {
      return fetch(url, {
        ...init,
        headers: buildRequestHeaders(init, nextToken),
        _retried: true,
      } as RequestInit);
    }
    transportHooks.onUnauthorized();
  }

  if (!response.ok) {
    let payload: ProblemDetailPayload | undefined;
    try {
      payload = (await response.json()) as ProblemDetailPayload;
    } catch {
      payload = undefined;
    }
    throw new ApiError(
      payload?.detail ?? `Request failed with status ${response.status}`,
      response.status,
      payload?.errorCode ?? 'API_ERROR',
      payload?.correlationId ?? response.headers.get('X-Request-Id') ?? undefined,
      payload?.fieldErrors ?? [],
      payload?.retryAfterSeconds
    );
  }

  return response;
}

export async function apiFetch<T>(path: string, init?: ApiRequestOptions): Promise<T> {
  const response = await performAuthorizedFetch(path, init);

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }
  return JSON.parse(text) as T;
}

export async function apiFetchBlob(
  path: string,
  init?: ApiRequestOptions
): Promise<{ blob: Blob; filename: string | null }> {
  const response = await performAuthorizedFetch(path, init);
  const disposition = response.headers.get('Content-Disposition');
  const match = disposition?.match(/filename="?([^";]+)"?/i);
  const blob = await response.blob();
  return { blob, filename: match?.[1] ?? null };
}

export function fetchSystemHealth(): Promise<SystemHealth> {
  return apiFetch<SystemHealth>('/api/v1/system/health', { skipAuth: true });
}
