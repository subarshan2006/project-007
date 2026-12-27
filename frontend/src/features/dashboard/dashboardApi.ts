import { apiFetch } from '../../shared/api/apiClient';
import type { AuditLogView, MembershipStatus, UserStatus } from '../../shared/auth/authApi';
import type { BatchDto, BatchStatus, ClassSessionDto, TutorDto, TutorStatus } from '../batches/batchesApi';

export type PermissionOverrideEffect = 'GRANT' | 'REVOKE';

export interface PermissionItemDto {
  code: string;
  permissionGroup: string;
  description: string;
}

export interface PermissionGroupCatalogDto {
  group: string;
  permissions: PermissionItemDto[];
}

export interface RoleBaselineDto {
  code: string;
  name: string;
  permissions: string[];
}

export interface PermissionCatalogDto {
  groups: PermissionGroupCatalogDto[];
  roles: RoleBaselineDto[];
}

export interface PermissionOverrideItemDto {
  permissionCode: string;
  effect: PermissionOverrideEffect;
}

export interface AssignedBatchBrief {
  batchId: string;
  name: string;
  grade: string;
  status: BatchStatus;
  activeEnrollmentCount: number;
}

export interface TutorAccountDto {
  userId: string;
  tutorProfileId?: string | null;
  fullName: string;
  email: string;
  phone?: string | null;
  userStatus: UserStatus;
  membershipStatus: MembershipStatus;
  owner: boolean;
  tutorStatus?: TutorStatus | null;
  subjects: string[];
  roles: string[];
  permissions: string[];
  availableModes: ('ADMIN' | 'TUTOR')[];
  permissionOverrides: PermissionOverrideItemDto[];
  assignedBatches: AssignedBatchBrief[];
  pendingSessionCount: number;
  joinedAt: string;
  lastLoginAt?: string | null;
}

export interface DisableTutorResultDto {
  account: TutorAccountDto;
  updatedBatches: number;
  updatedFutureSessions: number;
  replacementTutorId?: string | null;
}

export interface CentreSummary {
  id: string;
  code: string;
  name: string;
  currencyCode: string;
  timezone: string;
}

export interface AttendanceHook {
  sprintTag: string;
  pendingAttendanceSessions: number;
  todaySessionsTotal: number;
  ready: boolean;
}

export interface FeeHook {
  sprintTag: string;
  currencyCode: string;
  pendingInvoicesCount: number;
  overdueAmount: string;
  ready: boolean;
}

export interface NotificationHook {
  sprintTag: string;
  queuedCount: number;
  ready: boolean;
}

export interface AcademicHook {
  sprintTag: string;
  recentTestsCount: number;
  pendingRemarksCount: number;
  ready: boolean;
}

export interface LiveMetrics {
  todayPresent: number;
  todayAbsent: number;
  todayLate: number;
  todayLeave: number;
  monthlyExpectedFees: string;
  monthlyCollectedFees: string;
  monthlyPendingFees: string;
  pendingDailyStudyCount: number;
  upcomingExamsCount: number;
  pendingParentCommunications: number;
  failedWhatsAppCount: number;
  recentAnnouncementsCount: number;
  feeFollowUpsCount: number;
  attendancePendingCount: number;
}

export interface DashboardChartsData {
  attendanceTrend: Array<{ label: string; presentRate: number; presentCount: number; totalCount: number }>;
  monthlyFeeCollection: Array<{ month: string; expected: number; collected: number }>;
  admissionTrend: Array<{ month: string; admissions: number }>;
  batchAttendance: Array<{ batchName: string; attendanceRate: number; presentCount: number; totalCount: number }>;
  dailyStudyCompletion: Array<{ label: string; sessionsTotal: number; updatesSubmitted: number; completionRate: number }>;
  monthlyIncomeExpenses: Array<{ month: string; income: number; expenses: number }>;
}

export interface AdminDashboardDto {
  centre: CentreSummary;
  studentStats: {
    total: number;
    active: number;
    inactive: number;
    archived: number;
  };
  batchStats: {
    total: number;
    active: number;
    inactive: number;
    unassignedActiveCount: number;
    totalActiveEnrollments: number;
  };
  tutorStats: {
    activeTutors: number;
    todayClassesCount: number;
    pendingAttendanceCount: number;
  };
  todayClasses: ClassSessionDto[];
  upcomingClasses: ClassSessionDto[];
  unassignedBatches: BatchDto[];
  hooks: {
    attendance: AttendanceHook;
    fees: FeeHook;
    notifications: NotificationHook;
  };
  recentActivity: AuditLogView[];
  liveMetrics?: LiveMetrics;
  charts?: DashboardChartsData;
}

export interface TutorDashboardDto {
  centre: CentreSummary;
  hasTutorProfile: boolean;
  tutorProfile?: TutorDto | null;
  canSwitchToAdmin: boolean;
  summary: {
    assignedBatchCount: number;
    assignedStudentCount: number;
    todayClassesCount: number;
    upcomingClassesCount: number;
    pendingAttendanceCount: number;
  };
  assignedBatches: BatchDto[];
  todayClasses: ClassSessionDto[];
  pendingAttendanceSessions: ClassSessionDto[];
  upcomingClasses: ClassSessionDto[];
  hooks: {
    attendance: AttendanceHook;
    academics: AcademicHook;
    notifications: NotificationHook;
  };
}

export function fetchAdminDashboard(): Promise<AdminDashboardDto> {
  return apiFetch<AdminDashboardDto>('/api/v1/dashboard/admin');
}

export function fetchTutorDashboard(): Promise<TutorDashboardDto> {
  return apiFetch<TutorDashboardDto>('/api/v1/dashboard/tutor');
}

export function fetchPermissionCatalog(): Promise<PermissionCatalogDto> {
  return apiFetch<PermissionCatalogDto>('/api/v1/centre/permissions');
}

export function fetchTutorAccounts(): Promise<TutorAccountDto[]> {
  return apiFetch<TutorAccountDto[]>('/api/v1/centre/tutors');
}

export function createTutorAccount(payload: {
  fullName: string;
  email: string;
  phone?: string;
  password?: string;
  subjects: string[];
  roles: string[];
  permissionOverrides?: PermissionOverrideItemDto[];
  assignBatchIds?: string[];
}): Promise<TutorAccountDto> {
  return apiFetch<TutorAccountDto>('/api/v1/centre/tutors', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function enableSelfAsTutor(subjects: string[] = []): Promise<TutorAccountDto> {
  return apiFetch<TutorAccountDto>('/api/v1/centre/tutors/enable-self', {
    method: 'POST',
    body: JSON.stringify({ subjects }),
  });
}

export function updateTutorPermissions(
  userId: string,
  payload: {
    roles: string[];
    permissionOverrides: PermissionOverrideItemDto[];
  }
): Promise<TutorAccountDto> {
  return apiFetch<TutorAccountDto>(`/api/v1/centre/tutors/${userId}/permissions`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function syncTutorBatches(userId: string, batchIds: string[]): Promise<TutorAccountDto> {
  return apiFetch<TutorAccountDto>(`/api/v1/centre/tutors/${userId}/batches`, {
    method: 'PUT',
    body: JSON.stringify({ batchIds }),
  });
}

export function disableTutorAccount(
  userId: string,
  replacementTutorId?: string | null
): Promise<DisableTutorResultDto> {
  return apiFetch<DisableTutorResultDto>(`/api/v1/centre/tutors/${userId}/disable`, {
    method: 'POST',
    body: JSON.stringify({ replacementTutorId: replacementTutorId || null }),
  });
}

export function reactivateTutorAccount(userId: string): Promise<TutorAccountDto> {
  return apiFetch<TutorAccountDto>(`/api/v1/centre/tutors/${userId}/reactivate`, {
    method: 'POST',
  });
}

export function updateTutorProfile(
  userId: string,
  payload: { fullName?: string; phone?: string; subjects?: string[] }
): Promise<TutorAccountDto> {
  return apiFetch<TutorAccountDto>(`/api/v1/centre/tutors/${userId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}
