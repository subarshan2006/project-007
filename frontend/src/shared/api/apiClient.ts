import { appEnv } from '../config/env';

export interface ProblemDetailPayload {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  errorCode?: string;
  correlationId?: string;
  timestamp?: string;
  fieldErrors?: Array<{ field: string; message: string }>;
}

export class ApiError extends Error {
  readonly status: number;
  readonly errorCode: string;
  readonly correlationId?: string;

  constructor(message: string, status: number, errorCode = 'API_ERROR', correlationId?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.errorCode = errorCode;
    this.correlationId = correlationId;
  }
}

export interface SystemHealth {
  status: string;
  service: string;
  profile: string;
  utcTimestamp: string;
}

function generateRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

export async function apiFetch<T>(path: string, init?: RequestInit): Promise<T> {
  const url = `${appEnv.apiBaseUrl}${path}`;
  const headers = new Headers(init?.headers);
  if (!headers.has('X-Request-Id')) {
    headers.set('X-Request-Id', generateRequestId());
  }
  if (init?.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const response = await fetch(url, { ...init, headers });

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
      payload?.correlationId ?? response.headers.get('X-Request-Id') ?? undefined
    );
  }

  return (await response.json()) as T;
}

export function fetchSystemHealth(): Promise<SystemHealth> {
  return apiFetch<SystemHealth>('/api/v1/system/health');
}
