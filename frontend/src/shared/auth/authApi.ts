import { apiFetch } from '../api/apiClient';

export type TenantStatus = 'PENDING_ACTIVATION' | 'ACTIVE' | 'SUSPENDED';
export type UserStatus = 'PENDING_ACTIVATION' | 'ACTIVE' | 'DISABLED';
export type MembershipStatus = 'ACTIVE' | 'SUSPENDED' | 'REVOKED';
export type BackendWorkspaceMode = 'ADMIN' | 'TUTOR';

export interface UserSummary {
  id: string;
  email: string;
  fullName: string;
  phone?: string | null;
  status: UserStatus;
  emailVerified: boolean;
  owner: boolean;
  roles: string[];
  permissions: string[];
  availableModes?: BackendWorkspaceMode[];
  lastLoginAt?: string | null;
}

export function resolveAvailableWorkspaceModes(user: UserSummary | null): ('admin' | 'tutor')[] {
  if (!user) {
    return ['admin', 'tutor'];
  }
  if (user.availableModes && user.availableModes.length > 0) {
    const mapped = user.availableModes
      .map((m) => (m === 'ADMIN' ? 'admin' : 'tutor') as 'admin' | 'tutor')
      .filter((v, idx, arr) => arr.indexOf(v) === idx);
    if (mapped.length > 0) {
      return mapped;
    }
  }
  const perms = new Set(user.permissions ?? []);
  const roles = new Set(user.roles ?? []);
  const canAdmin =
    roles.has('CENTRE_ADMIN') ||
    [
      'CENTRE_MANAGE',
      'USERS_MANAGE_TUTORS',
      'SETTINGS_MANAGE',
      'STUDENT_VIEW_ALL',
      'BATCH_VIEW_ALL',
      'REPORTS_VIEW_ALL',
    ].some((p) => perms.has(p));

  const canTutor =
    roles.has('TUTOR') ||
    roles.has('CENTRE_ADMIN') ||
    ['BATCH_VIEW_ASSIGNED', 'STUDENT_VIEW_ASSIGNED', 'ATTENDANCE_MARK', 'ACADEMICS_MANAGE'].some((p) =>
      perms.has(p)
    );

  const modes: ('admin' | 'tutor')[] = [];
  if (canAdmin) modes.push('admin');
  if (canTutor) modes.push('tutor');
  return modes.length > 0 ? modes : ['tutor'];
}

export interface CentreProfile {
  id: string;
  code: string;
  name: string;
  ownerName: string;
  contactEmail: string;
  phone: string;
  address: string;
  status: TenantStatus;
  timezone: string;
  currencyCode: string;
  attendanceLatePolicy: string;
  attendanceLeavePolicy?: string;
  billingMode: string;
  whatsappEnabled: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface AuthSession {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresInSeconds: number;
  accessTokenExpiresAt: string;
  sessionId: string;
  user: UserSummary;
  centre: CentreProfile;
}

export interface CentreRegistrationPayload {
  centreName: string;
  centreCode?: string;
  ownerFullName: string;
  email: string;
  phone: string;
  address: string;
  password: string;
  timezone: string;
  currencyCode: string;
}

export interface CentreRegistrationResponse {
  tenantId: string;
  tenantCode: string;
  centreName: string;
  timezone: string;
  ownerUserId: string;
  email: string;
  accountStatus: string;
  activationRequired: boolean;
  devActivationToken?: string | null;
}

export interface AccountActivationResponse {
  activated: boolean;
  email: string;
  tenantCode: string;
  centreName: string;
}

export interface GenericMessageResponse {
  message: string;
}

export interface ActiveSessionView {
  id: string;
  userAgent?: string | null;
  ipAddress?: string | null;
  createdAt: string;
  lastUsedAt: string;
  expiresAt: string;
  current: boolean;
}

export interface MeResponse {
  user: UserSummary;
  centre: CentreProfile;
  sessionId: string;
}

export interface AuditLogView {
  id: string;
  actorUserId?: string | null;
  action: string;
  entityType: string;
  entityId: string;
  beforeState?: Record<string, unknown> | null;
  afterState?: Record<string, unknown> | null;
  correlationId?: string | null;
  createdAt: string;
}

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}

export interface CentreMemberDto {
  userId: string;
  email: string;
  fullName: string;
  phone?: string | null;
  userStatus: UserStatus;
  membershipStatus: MembershipStatus;
  owner: boolean;
  roles: string[];
  joinedAt: string;
  lastLoginAt?: string | null;
}

export interface UpdateCentrePayload {
  name?: string;
  ownerName?: string;
  contactEmail?: string;
  phone?: string;
  address?: string;
  timezone?: string;
  currencyCode?: string;
  attendanceLatePolicy?: string;
  attendanceLeavePolicy?: string;
  whatsappEnabled?: boolean;
}

export function registerCentre(payload: CentreRegistrationPayload): Promise<CentreRegistrationResponse> {
  return apiFetch<CentreRegistrationResponse>('/api/v1/auth/register-centre', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify(payload),
  });
}

export function activateAccount(token: string): Promise<AccountActivationResponse> {
  return apiFetch<AccountActivationResponse>('/api/v1/auth/activate', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ token }),
  });
}

export function resendActivation(email: string): Promise<GenericMessageResponse> {
  return apiFetch<GenericMessageResponse>('/api/v1/auth/activate/resend', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ email }),
  });
}

export function loginWithPassword(
  email: string,
  password: string,
  tenantCode?: string
): Promise<AuthSession> {
  return apiFetch<AuthSession>('/api/v1/auth/login', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({
      email,
      password,
      tenantCode: tenantCode?.trim() ? tenantCode.trim() : undefined,
    }),
  });
}

export function loginWithDemo(role: 'ADMIN' | 'TUTOR' = 'ADMIN'): Promise<AuthSession> {
  return apiFetch<AuthSession>('/api/v1/dev/demo-login', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ role }),
  });
}

export function refreshAuthSession(refreshToken: string): Promise<AuthSession> {
  return apiFetch<AuthSession>('/api/v1/auth/refresh', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ refreshToken }),
  });
}

export function logoutAuthSession(): Promise<void> {
  return apiFetch<void>('/api/v1/auth/logout', { method: 'POST' });
}

export function logoutAllAuthSessions(): Promise<void> {
  return apiFetch<void>('/api/v1/auth/logout-all', { method: 'POST' });
}

export function fetchCurrentMe(): Promise<MeResponse> {
  return apiFetch<MeResponse>('/api/v1/auth/me');
}

export function listActiveSessions(): Promise<ActiveSessionView[]> {
  return apiFetch<ActiveSessionView[]>('/api/v1/auth/sessions');
}

export function revokeActiveSession(sessionId: string): Promise<void> {
  return apiFetch<void>(`/api/v1/auth/sessions/${sessionId}`, { method: 'DELETE' });
}

export function requestPasswordReset(email: string): Promise<GenericMessageResponse> {
  return apiFetch<GenericMessageResponse>('/api/v1/auth/password-reset/request', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ email }),
  });
}

export function confirmPasswordReset(
  token: string,
  newPassword: string
): Promise<GenericMessageResponse> {
  return apiFetch<GenericMessageResponse>('/api/v1/auth/password-reset/confirm', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ token, newPassword }),
  });
}

export function fetchCurrentCentre(): Promise<CentreProfile> {
  return apiFetch<CentreProfile>('/api/v1/centre');
}

export function updateCurrentCentre(payload: UpdateCentrePayload): Promise<CentreProfile> {
  return apiFetch<CentreProfile>('/api/v1/centre', {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function fetchCentreAuditLogs(page = 0, size = 15): Promise<PageResponse<AuditLogView>> {
  return apiFetch<PageResponse<AuditLogView>>(`/api/v1/centre/audit-logs?page=${page}&size=${size}`);
}

export function fetchCentreMembers(): Promise<CentreMemberDto[]> {
  return apiFetch<CentreMemberDto[]>('/api/v1/centre/members');
}
