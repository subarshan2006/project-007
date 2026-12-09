import { apiFetch, apiFetchBlob } from '../../shared/api/apiClient';

export type ReportType =
  | 'DAILY_ATTENDANCE'
  | 'MONTHLY_ATTENDANCE'
  | 'FINANCE'
  | 'CENTRE_ADMIN'
  | 'STUDENT_INDIVIDUAL';

export type ExportFormat = 'PDF' | 'XLSX' | 'CSV';

export type ReportJobStatus = 'QUEUED' | 'PROCESSING' | 'COMPLETED' | 'FAILED';

export interface NotificationBreakdown {
  totalAbsentAlerts: number;
  sentCount: number;
  deliveredCount: number;
  readCount: number;
  failedCount: number;
  queuedCount: number;
  cancelledCount: number;
}

export interface DailySessionReportRow {
  sessionId: string;
  batchId: string;
  batchName: string;
  subject: string;
  tutorName: string;
  startsAt: string;
  endsAt: string;
  sessionStatus: string;
  finalized: boolean;
  eligibleCount: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  unmarkedCount: number;
  attendanceRate: number;
  notifications: NotificationBreakdown;
}

export interface DailyBatchBreakdownRow {
  batchId: string;
  batchName: string;
  scheduledSessions: number;
  finalizedSessions: number;
  cancelledSessions: number;
  eligibleTotal: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  attendanceRate: number;
}

export interface DailyAttendanceReport {
  date: string;
  timezone: string;
  scope: string;
  latePolicy: string;
  leavePolicy: string;
  scheduledSessions: number;
  finalizedSessions: number;
  cancelledSessions: number;
  totalEligible: number;
  totalPresent: number;
  totalAbsent: number;
  totalLate: number;
  totalLeave: number;
  overallAttendanceRate: number;
  notificationSummary: NotificationBreakdown;
  sessions: DailySessionReportRow[];
  batchBreakdown: DailyBatchBreakdownRow[];
}

export interface DailyTrendPoint {
  date: string;
  sessionsCount: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  attendanceRate: number;
}

export interface BatchComparisonRow {
  batchId: string;
  batchName: string;
  activeSessions: number;
  totalMarked: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  attendanceRate: number;
}

export interface StudentAttendanceComparisonRow {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  grade: string | null;
  eligibleMarkedCount: number;
  presentCount: number;
  absentCount: number;
  lateCount: number;
  leaveCount: number;
  attendanceRate: number;
}

export interface MonthlyAttendanceReport {
  billingMonth: string;
  fromDate: string;
  toDate: string;
  timezone: string;
  scope: string;
  latePolicy: string;
  leavePolicy: string;
  totalActiveSessions: number;
  cancelledSessions: number;
  totalMarkedRecords: number;
  overallAttendanceRate: number;
  absenceTrend: DailyTrendPoint[];
  batchComparison: BatchComparisonRow[];
  studentComparison: StudentAttendanceComparisonRow[];
}

export interface CollectionTrendPoint {
  period: string;
  invoiceCount: number;
  billedAmount: number;
  collectedNetAmount: number;
  refundedAmount: number;
}

export interface InvoiceReportRow {
  invoiceId: string;
  invoiceNumber: string;
  studentId: string;
  studentName: string;
  billingMonth: string;
  issueDate: string;
  dueDate: string;
  status: string;
  totalAmount: number;
  discountAmount: number;
  lateFeeAmount: number;
  waivedAmount: number;
  netCollectedAmount: number;
  refundedAmount: number;
  balanceAmount: number;
}

export interface FinanceReport {
  fromDate: string;
  toDate: string;
  timezone: string;
  currencyCode: string;
  totalInvoices: number;
  overdueInvoicesCount: number;
  totalBilled: number;
  totalDiscounts: number;
  totalLateFees: number;
  totalWaived: number;
  totalCollectedGross: number;
  totalRefunded: number;
  netCollected: number;
  totalOutstanding: number;
  overdueAmount: number;
  reconciled: boolean;
  collectionTrend: CollectionTrendPoint[];
  invoices: InvoiceReportRow[];
}

export interface TutorActivityReportRow {
  tutorId: string;
  tutorName: string;
  status: string;
  assignedBatchesCount: number;
  totalSessionsInPeriod: number;
  completedSessionsInPeriod: number;
  cancelledSessionsInPeriod: number;
  attendanceRecordsMarked: number;
}

export interface BatchAdminReportRow {
  batchId: string;
  batchName: string;
  grade: string | null;
  assignedTutorName: string | null;
  status: string;
  capacity: number | null;
  activeEnrollmentCount: number;
}

export interface CentreAdminReport {
  fromDate: string;
  toDate: string;
  timezone: string;
  totalStudents: number;
  activeStudents: number;
  newAdmissionsInPeriod: number;
  inactiveStudents: number;
  archivedStudents: number;
  activeBatches: number;
  inactiveBatches: number;
  unassignedActiveBatches: number;
  activeTutors: number;
  batches: BatchAdminReportRow[];
  tutorActivity: TutorActivityReportRow[];
}

export interface StudentIndividualReport {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  grade: string | null;
  status: string;
  joiningDate: string | null;
  fromDate: string;
  toDate: string;
  timezone: string;
  currencyCode: string;
  attendanceMarked: number;
  attendancePresent: number;
  attendanceAbsent: number;
  attendanceLate: number;
  attendanceLeave: number;
  attendancePercentage: number;
  totalBilled: number;
  totalPaid: number;
  outstandingBalance: number;
  recordedTestsCount: number;
  tutorRemarksCount: number;
  whatsappNotificationsSent: number;
  enrolledBatchNames: string[];
  invoices: InvoiceReportRow[];
}

export interface ReportJobDto {
  id: string;
  reportType: ReportType;
  exportFormat: ExportFormat;
  scope: string;
  status: ReportJobStatus;
  errorMessage: string | null;
  rowCount: number;
  startedAt: string | null;
  completedAt: string | null;
  createdAt: string;
  parameters: Record<string, unknown>;
}

export interface BatchOption {
  id: string;
  name: string;
}

export interface StudentOption {
  id: string;
  fullName: string;
  admissionNumber: string;
}

interface PageResponse<T> {
  items: T[];
}

export interface ReportFilterParams {
  date?: string;
  month?: string;
  fromDate?: string;
  toDate?: string;
  batchId?: string;
  studentId?: string;
  scope?: string;
}

function toQueryString(params: Record<string, string | undefined>): string {
  const qs = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value && value.trim()) {
      qs.set(key, value.trim());
    }
  });
  const encoded = qs.toString();
  return encoded ? `?${encoded}` : '';
}

export function getDailyAttendanceReport(
  params: Pick<ReportFilterParams, 'date' | 'batchId' | 'scope'>
): Promise<DailyAttendanceReport> {
  return apiFetch<DailyAttendanceReport>(
    `/api/v1/reports/attendance/daily${toQueryString({
      date: params.date,
      batchId: params.batchId,
      scope: params.scope,
    })}`
  );
}

export function getMonthlyAttendanceReport(
  params: Pick<ReportFilterParams, 'month' | 'batchId' | 'scope'>
): Promise<MonthlyAttendanceReport> {
  return apiFetch<MonthlyAttendanceReport>(
    `/api/v1/reports/attendance/monthly${toQueryString({
      month: params.month,
      batchId: params.batchId,
      scope: params.scope,
    })}`
  );
}

export function getFinanceReport(
  params: Pick<ReportFilterParams, 'fromDate' | 'toDate'>
): Promise<FinanceReport> {
  return apiFetch<FinanceReport>(
    `/api/v1/reports/finance${toQueryString({
      fromDate: params.fromDate,
      toDate: params.toDate,
    })}`
  );
}

export function getCentreAdminReport(
  params: Pick<ReportFilterParams, 'fromDate' | 'toDate'>
): Promise<CentreAdminReport> {
  return apiFetch<CentreAdminReport>(
    `/api/v1/reports/centre${toQueryString({
      fromDate: params.fromDate,
      toDate: params.toDate,
    })}`
  );
}

export function getStudentIndividualReport(
  studentId: string,
  params: Pick<ReportFilterParams, 'fromDate' | 'toDate' | 'scope'>
): Promise<StudentIndividualReport> {
  return apiFetch<StudentIndividualReport>(
    `/api/v1/reports/students/${encodeURIComponent(studentId)}${toQueryString({
      fromDate: params.fromDate,
      toDate: params.toDate,
      scope: params.scope,
    })}`
  );
}

export function downloadDirectReport(
  reportType: ReportType,
  format: ExportFormat,
  params: ReportFilterParams
): Promise<{ blob: Blob; filename: string | null }> {
  return apiFetchBlob(
    `/api/v1/reports/export${toQueryString({
      reportType,
      format,
      date: params.date,
      month: params.month,
      fromDate: params.fromDate,
      toDate: params.toDate,
      batchId: params.batchId,
      studentId: params.studentId,
      scope: params.scope,
    })}`
  );
}

export function listReportJobs(): Promise<ReportJobDto[]> {
  return apiFetch<ReportJobDto[]>('/api/v1/reports/jobs');
}

export function createReportJob(payload: {
  reportType: ReportType;
  exportFormat: ExportFormat;
  date?: string;
  month?: string;
  fromDate?: string;
  toDate?: string;
  batchId?: string;
  studentId?: string;
  scope?: string;
  runSynchronously?: boolean;
}): Promise<ReportJobDto> {
  return apiFetch<ReportJobDto>('/api/v1/reports/jobs', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function downloadReportJob(jobId: string): Promise<{ blob: Blob; filename: string | null }> {
  return apiFetchBlob(`/api/v1/reports/jobs/${encodeURIComponent(jobId)}/download`);
}

export async function listReportBatchOptions(): Promise<BatchOption[]> {
  const page = await apiFetch<PageResponse<BatchOption>>('/api/v1/batches?page=0&size=100');
  return page.items ?? [];
}

export async function listReportStudentOptions(): Promise<StudentOption[]> {
  const page = await apiFetch<PageResponse<StudentOption>>('/api/v1/students?page=0&size=100');
  return page.items ?? [];
}
