import { apiFetch } from '../../shared/api/apiClient';
import { type PageResponse } from '../../shared/auth/authApi';

export type BatchStatus = 'ACTIVE' | 'INACTIVE';
export type TutorStatus = 'ACTIVE' | 'INACTIVE';
export type EnrollmentStatus = 'ACTIVE' | 'TRANSFERRED' | 'WITHDRAWN';
export type SessionType = 'RECURRING' | 'ONE_OFF' | 'RESCHEDULED_REPLACEMENT';
export type SessionStatus = 'SCHEDULED' | 'CANCELLED' | 'RESCHEDULED' | 'COMPLETED';
export type DayOfWeek =
  | 'MONDAY'
  | 'TUESDAY'
  | 'WEDNESDAY'
  | 'THURSDAY'
  | 'FRIDAY'
  | 'SATURDAY'
  | 'SUNDAY';

export interface TutorDto {
  id: string;
  userId?: string | null;
  fullName: string;
  email?: string | null;
  phone?: string | null;
  subjects: string[];
  status: 'ACTIVE' | 'INACTIVE';
  createdAt: string;
}

export interface BatchDto {
  id: string;
  name: string;
  code?: string | null;
  subjects: string[];
  grade: string;
  capacity?: number | null;
  assignedTutor?: {
    id: string;
    fullName: string;
    email?: string | null;
    status: string;
  } | null;
  defaultRoom?: string | null;
  status: BatchStatus;
  notes?: string | null;
  activeEnrollmentCount: number;
  deactivatedAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface EnrollmentDto {
  id: string;
  batchId: string;
  studentId: string;
  studentName: string;
  admissionNumber: string;
  studentGrade: string;
  enrolledFrom: string;
  enrolledTo?: string | null;
  status: EnrollmentStatus;
  transferTargetBatchId?: string | null;
  notes?: string | null;
  createdAt: string;
}

export interface ScheduleDto {
  id: string;
  batchId: string;
  dayOfWeek: DayOfWeek;
  startTime: string;
  endTime: string;
  spansNextDay: boolean;
  effectiveFrom: string;
  effectiveTo?: string | null;
  room?: string | null;
  active: boolean;
}

export interface ClassSessionDto {
  id: string;
  batchId: string;
  batchName: string;
  scheduleId?: string | null;
  tutorId?: string | null;
  tutorName?: string | null;
  sessionDate: string;
  startsAt: string;
  endsAt: string;
  timezone: string;
  subject?: string | null;
  room?: string | null;
  sessionType: SessionType;
  status: SessionStatus;
  cancellationReason?: string | null;
  rescheduledFromSessionId?: string | null;
  hasAttendance: boolean;
  attendanceFinalized?: boolean;
  attendanceFinalizedAt?: string | null;
  attendanceVersion?: number;
}

export interface SessionGenerationResult {
  batchId: string;
  fromDate: string;
  toDate: string;
  createdCount: number;
  alreadyExistingCount: number;
  skippedHolidayCount: number;
  sessions: ClassSessionDto[];
}

export interface HolidayDto {
  id: string;
  holidayDate: string;
  name: string;
  batchId?: string | null;
  notes?: string | null;
  cancelledSessionsCount: number;
  createdAt: string;
}

export interface EligibleStudentDto {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  grade: string;
  enrolledFrom: string;
  enrolledTo?: string | null;
  enrollmentStatus: EnrollmentStatus;
}

export function fetchTutors(): Promise<TutorDto[]> {
  return apiFetch<TutorDto[]>('/api/v1/tutors');
}

export function createTutor(payload: {
  fullName: string;
  email?: string;
  phone?: string;
  subjects: string[];
}): Promise<TutorDto> {
  return apiFetch<TutorDto>('/api/v1/tutors', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchBatches(params: {
  query?: string;
  status?: BatchStatus | '';
  grade?: string;
  scope?: 'ALL' | 'ASSIGNED';
  page?: number;
  size?: number;
}): Promise<PageResponse<BatchDto>> {
  const qs = new URLSearchParams();
  if (params.query?.trim()) qs.set('query', params.query.trim());
  if (params.status) qs.set('status', params.status);
  if (params.grade?.trim()) qs.set('grade', params.grade.trim());
  if (params.scope) qs.set('scope', params.scope);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 50));
  return apiFetch<PageResponse<BatchDto>>(`/api/v1/batches?${qs.toString()}`);
}

export function fetchBatch(batchId: string): Promise<BatchDto> {
  return apiFetch<BatchDto>(`/api/v1/batches/${batchId}`);
}

export function createBatch(payload: {
  name: string;
  code?: string;
  subjects: string[];
  grade: string;
  capacity?: number;
  assignedTutorId?: string;
  defaultRoom?: string;
  notes?: string;
}): Promise<BatchDto> {
  return apiFetch<BatchDto>('/api/v1/batches', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function deactivateBatch(batchId: string, reason?: string): Promise<BatchDto> {
  return apiFetch<BatchDto>(`/api/v1/batches/${batchId}/deactivate`, {
    method: 'POST',
    body: JSON.stringify({ reason: reason || undefined }),
  });
}

export function activateBatch(batchId: string): Promise<BatchDto> {
  return apiFetch<BatchDto>(`/api/v1/batches/${batchId}/activate`, { method: 'POST' });
}

export function fetchBatchEnrollments(batchId: string): Promise<EnrollmentDto[]> {
  return apiFetch<EnrollmentDto[]>(`/api/v1/batches/${batchId}/enrollments`);
}

export function enrollStudentInBatch(
  batchId: string,
  payload: { studentId: string; enrolledFrom?: string; allowScheduleConflict?: boolean }
): Promise<EnrollmentDto> {
  return apiFetch<EnrollmentDto>(`/api/v1/batches/${batchId}/enrollments`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function withdrawStudentFromBatch(
  batchId: string,
  studentId: string,
  effectiveTo?: string
): Promise<EnrollmentDto> {
  return apiFetch<EnrollmentDto>(`/api/v1/batches/${batchId}/enrollments/${studentId}/withdraw`, {
    method: 'POST',
    body: JSON.stringify({ effectiveTo: effectiveTo || undefined }),
  });
}

export function transferStudentBetweenBatches(
  fromBatchId: string,
  studentId: string,
  payload: { targetBatchId: string; effectiveDate: string; notes?: string }
): Promise<EnrollmentDto> {
  return apiFetch<EnrollmentDto>(`/api/v1/batches/${fromBatchId}/enrollments/${studentId}/transfer`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchBatchSchedules(batchId: string): Promise<ScheduleDto[]> {
  return apiFetch<ScheduleDto[]>(`/api/v1/batches/${batchId}/schedules`);
}

export function createBatchSchedule(
  batchId: string,
  payload: {
    dayOfWeek: DayOfWeek;
    startTime: string;
    endTime: string;
    spansNextDay?: boolean;
    effectiveFrom?: string;
    room?: string;
  }
): Promise<ScheduleDto> {
  return apiFetch<ScheduleDto>(`/api/v1/batches/${batchId}/schedules`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function generateBatchSessions(
  batchId: string,
  fromDate: string,
  toDate: string
): Promise<SessionGenerationResult> {
  return apiFetch<SessionGenerationResult>(`/api/v1/batches/${batchId}/sessions/generate`, {
    method: 'POST',
    body: JSON.stringify({ fromDate, toDate }),
  });
}

export function createOneOffSession(
  batchId: string,
  payload: {
    sessionDate: string;
    startTime: string;
    endTime: string;
    spansNextDay?: boolean;
    room?: string;
    overrideHoliday?: boolean;
  }
): Promise<ClassSessionDto> {
  return apiFetch<ClassSessionDto>(`/api/v1/batches/${batchId}/sessions/one-off`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchClassSessions(params: {
  batchId?: string;
  fromDate?: string;
  toDate?: string;
  scope?: 'ALL' | 'ASSIGNED';
}): Promise<ClassSessionDto[]> {
  const qs = new URLSearchParams();
  if (params.batchId) qs.set('batchId', params.batchId);
  if (params.fromDate) qs.set('fromDate', params.fromDate);
  if (params.toDate) qs.set('toDate', params.toDate);
  if (params.scope) qs.set('scope', params.scope);
  return apiFetch<ClassSessionDto[]>(`/api/v1/class-sessions?${qs.toString()}`);
}

export function cancelClassSession(sessionId: string, reason?: string): Promise<ClassSessionDto> {
  return apiFetch<ClassSessionDto>(`/api/v1/class-sessions/${sessionId}/cancel`, {
    method: 'POST',
    body: JSON.stringify({ reason: reason || undefined }),
  });
}

export function rescheduleClassSession(
  sessionId: string,
  payload: {
    newDate: string;
    newStartTime: string;
    newEndTime: string;
    spansNextDay?: boolean;
    room?: string;
    reason?: string;
  }
): Promise<ClassSessionDto> {
  return apiFetch<ClassSessionDto>(`/api/v1/class-sessions/${sessionId}/reschedule`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchSessionEligibleStudents(sessionId: string): Promise<EligibleStudentDto[]> {
  return apiFetch<EligibleStudentDto[]>(`/api/v1/class-sessions/${sessionId}/eligible-students`);
}

export function fetchHolidays(): Promise<HolidayDto[]> {
  return apiFetch<HolidayDto[]>('/api/v1/holidays');
}

export function createHoliday(payload: {
  holidayDate: string;
  name: string;
  batchId?: string;
  notes?: string;
}): Promise<HolidayDto> {
  return apiFetch<HolidayDto>('/api/v1/holidays', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function deleteHoliday(holidayId: string): Promise<void> {
  return apiFetch<void>(`/api/v1/holidays/${holidayId}`, { method: 'DELETE' });
}
