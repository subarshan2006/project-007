import { apiFetch } from '../../shared/api/apiClient';
import type { BatchDto, ClassSessionDto } from '../batches/batchesApi';

export type AttendanceStatus = 'PRESENT' | 'ABSENT' | 'LATE' | 'LEAVE';

export interface AttendanceRecordDto {
  id: string;
  classSessionId: string;
  batchId: string;
  studentId: string;
  sessionDate: string;
  status: AttendanceStatus;
  remarks?: string | null;
  arrivalTime?: string | null;
  departureTime?: string | null;
  earlyDeparture?: boolean;
  lateArrival?: boolean;
  markedByUserId?: string | null;
  markedAt: string;
  finalized: boolean;
  finalizedAt?: string | null;
  version: number;
}

export interface CorrectionDto {
  id: string;
  attendanceRecordId: string;
  classSessionId: string;
  studentId: string;
  studentName: string;
  oldStatus: AttendanceStatus;
  newStatus: AttendanceStatus;
  oldRemarks?: string | null;
  newRemarks?: string | null;
  actorUserId?: string | null;
  reason: string;
  alertSuperseded: boolean;
  correctedAt: string;
}

export interface SessionStudentRowDto {
  recordId?: string | null;
  studentId: string;
  fullName: string;
  admissionNumber: string;
  grade: string;
  enrolledFrom: string;
  enrolledTo?: string | null;
  status?: AttendanceStatus | null;
  remarks?: string | null;
  arrivalTime?: string | null;
  departureTime?: string | null;
  earlyDeparture?: boolean;
  lateArrival?: boolean;
  finalized: boolean;
  version?: number | null;
  markedAt?: string | null;
  finalizedAt?: string | null;
}

export interface SessionAttendanceSheetDto {
  session: ClassSessionDto;
  attendanceLatePolicy: string;
  attendanceLeavePolicy: string;
  attendanceVersion: number;
  finalized: boolean;
  finalizedAt?: string | null;
  finalizedByUserId?: string | null;
  canMark: boolean;
  canCorrect: boolean;
  eligibleCount: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  unmarkedCount: number;
  absentOutboxQueuedCount: number;
  rows: SessionStudentRowDto[];
  corrections: CorrectionDto[];
}

export interface SubmitSessionAttendanceResponse {
  classSessionId: string;
  finalized: boolean;
  attendanceVersion: number;
  savedAt: string;
  totalProcessed: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  absentOutboxEventsQueued: number;
  sheet: SessionAttendanceSheetDto;
}

export interface CorrectionResultDto {
  record: AttendanceRecordDto;
  correction: CorrectionDto;
  outboxNotificationQueued: boolean;
  alertSuperseded: boolean;
}

export interface AttendanceSummaryStats {
  totalMarked: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  attendancePercentage: number;
  attendanceLatePolicy: string;
  attendanceLeavePolicy: string;
}

export interface DailySessionSummaryRow {
  session: ClassSessionDto;
  eligibleCount: number;
  markedCount: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  missingAttendance: boolean;
}

export interface DailyAttendanceSummaryDto {
  date: string;
  totalSessions: number;
  finalizedSessions: number;
  draftSessions: number;
  pendingSessions: number;
  cancelledSessions: number;
  sessions: DailySessionSummaryRow[];
}

export interface BatchAttendanceHistoryDto {
  batch: BatchDto;
  fromDate: string;
  toDate: string;
  summary: AttendanceSummaryStats;
  sessions: DailySessionSummaryRow[];
}

export interface StudentAttendanceRecordRow {
  recordId: string;
  classSessionId: string;
  batchId: string;
  batchName: string;
  sessionDate: string;
  startsAt?: string | null;
  endsAt?: string | null;
  status: AttendanceStatus;
  remarks?: string | null;
  finalized: boolean;
  finalizedAt?: string | null;
  version: number;
}

export interface StudentAttendanceHistoryDto {
  studentId: string;
  studentName: string;
  admissionNumber: string;
  grade: string;
  fromDate: string;
  toDate: string;
  summary: AttendanceSummaryStats;
  records: StudentAttendanceRecordRow[];
  corrections: CorrectionDto[];
}

export interface SubmitAttendancePayload {
  expectedVersion?: number;
  bulkStatus?: AttendanceStatus;
  confirmBulkMark?: boolean;
  entries: Array<{
    studentId: string;
    status: AttendanceStatus;
    remarks?: string;
    arrivalTime?: string;
    departureTime?: string;
    earlyDeparture?: boolean;
    lateArrival?: boolean;
    notifyArrivalDeparture?: boolean;
  }>;
}

export function fetchSessionAttendanceSheet(sessionId: string): Promise<SessionAttendanceSheetDto> {
  return apiFetch<SessionAttendanceSheetDto>(`/api/v1/attendance/sessions/${sessionId}`);
}

export function saveAttendanceDraft(
  sessionId: string,
  payload: SubmitAttendancePayload
): Promise<SubmitSessionAttendanceResponse> {
  return apiFetch<SubmitSessionAttendanceResponse>(`/api/v1/attendance/sessions/${sessionId}/draft`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function finalizeSessionAttendance(
  sessionId: string,
  payload: SubmitAttendancePayload,
  idempotencyKey?: string
): Promise<SubmitSessionAttendanceResponse> {
  const headers: HeadersInit = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {};
  return apiFetch<SubmitSessionAttendanceResponse>(`/api/v1/attendance/sessions/${sessionId}/finalize`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
  });
}

export function correctAttendanceRecord(
  recordId: string,
  payload: {
    expectedVersion?: number;
    newStatus: AttendanceStatus;
    remarks?: string;
    reason: string;
  }
): Promise<CorrectionResultDto> {
  return apiFetch<CorrectionResultDto>(`/api/v1/attendance/records/${recordId}/correct`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchDailyAttendanceSummary(date?: string): Promise<DailyAttendanceSummaryDto> {
  const qs = date ? `?date=${encodeURIComponent(date)}` : '';
  return apiFetch<DailyAttendanceSummaryDto>(`/api/v1/attendance/history/daily${qs}`);
}

export function fetchBatchAttendanceHistory(
  batchId: string,
  fromDate?: string,
  toDate?: string
): Promise<BatchAttendanceHistoryDto> {
  const qs = new URLSearchParams();
  if (fromDate) qs.set('fromDate', fromDate);
  if (toDate) qs.set('toDate', toDate);
  return apiFetch<BatchAttendanceHistoryDto>(
    `/api/v1/attendance/history/batches/${batchId}?${qs.toString()}`
  );
}

export function fetchStudentAttendanceHistory(
  studentId: string,
  fromDate?: string,
  toDate?: string
): Promise<StudentAttendanceHistoryDto> {
  const qs = new URLSearchParams();
  if (fromDate) qs.set('fromDate', fromDate);
  if (toDate) qs.set('toDate', toDate);
  return apiFetch<StudentAttendanceHistoryDto>(
    `/api/v1/attendance/history/students/${studentId}?${qs.toString()}`
  );
}
