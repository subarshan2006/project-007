import { apiFetch } from '../../shared/api/apiClient';

export type GradingPolicy = 'PERCENTAGE' | 'PASS_FAIL' | 'GRADE_BANDS';
export type TestStatus = 'DRAFT' | 'PUBLISHED' | 'CANCELLED';
export type TestAttendanceStatus = 'APPEARED' | 'ABSENT' | 'EXEMPT';
export type RemarkApprovalStatus = 'DRAFT' | 'PENDING_REVIEW' | 'APPROVED' | 'REJECTED';
export type AnnouncementScope = 'CENTRE_WIDE' | 'BATCH' | 'CUSTOM_STUDENTS';
export type AnnouncementCategory =
  | 'GENERAL'
  | 'TEST_ALERT'
  | 'CLASS_REMINDER'
  | 'ATTENDANCE_ALERT'
  | 'FEE_REMINDER';

export interface SubjectDto {
  id: string;
  code: string | null;
  name: string;
  active: boolean;
}

export interface TestDto {
  id: string;
  batchId: string;
  batchName: string;
  subjectId: string | null;
  subjectName: string;
  title: string;
  testDate: string;
  maxMarks: number;
  passingMarks: number;
  gradingPolicy: GradingPolicy;
  status: TestStatus;
  assignedTutorId: string | null;
  cancelReason: string | null;
  recordedResultsCount: number;
  passedCount: number;
  classAveragePercentage: number;
  version: number;
  publishedAt: string | null;
  cancelledAt: string | null;
  createdAt: string;
}

export interface TestResultDto {
  id: string;
  testId: string;
  studentId: string;
  studentName: string;
  admissionNumber: string;
  attendanceStatus: TestAttendanceStatus;
  marksObtained: number | null;
  maxMarks: number;
  percentage: number | null;
  gradeLabel: string | null;
  passed: boolean | null;
  remarks: string | null;
  revisionCount: number;
  updatedAt: string;
}

export interface TestResultNotificationSummary {
  testId: string;
  eligibleCount: number;
  sentCount: number;
  queuedCount: number;
  skippedOrFailedCount: number;
}

export interface TestResultRevisionDto {
  id: string;
  testResultId: string;
  testId: string;
  studentId: string;
  studentName: string;
  previousMarks: number | null;
  newMarks: number | null;
  previousAttendanceStatus: TestAttendanceStatus;
  newAttendanceStatus: TestAttendanceStatus;
  revisionReason: string;
  createdAt: string;
}

export interface StudentTestTrendPoint {
  testId: string;
  title: string;
  subjectName: string;
  testDate: string;
  attendanceStatus: TestAttendanceStatus;
  marksObtained: number | null;
  maxMarks: number;
  percentage: number | null;
  gradeLabel: string | null;
  passed: boolean | null;
}

export interface StudentProgressSummaryRow {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  testsAppeared: number;
  testsAbsent: number;
  testsExempt: number;
  passedTests: number;
  averagePercentage: number;
  attendancePercentage: number;
  trendLabel: string;
  testHistory: StudentTestTrendPoint[];
}

export interface AcademicAnalyticsDto {
  batchId: string | null;
  publishedTestsCount: number;
  totalAppearedEntries: number;
  overallAveragePercentage: number;
  passRatePercentage: number;
  studentProgress: StudentProgressSummaryRow[];
}

export interface TutorRemarkDto {
  id: string;
  studentId: string;
  studentName: string;
  batchId: string | null;
  authorName: string;
  remarkText: string;
  aiGenerated: boolean;
  aiInsufficientData: boolean;
  aiDataPointsCount: number;
  aiTrendFlag: string | null;
  uiDisclosureBadge: string;
  approvalStatus: RemarkApprovalStatus;
  approvedByName: string | null;
  approvedAt: string | null;
  rejectionReason: string | null;
  parentVisible: boolean;
  deliveredAt: string | null;
  version: number;
  createdAt: string;
}

export interface AnnouncementRecipientDto {
  id: string;
  studentId: string;
  studentName: string;
  guardianId: string | null;
  recipientPhone: string | null;
  deliveryStatus: 'QUEUED' | 'SENT' | 'SKIPPED_INACTIVE' | 'SKIPPED_OPT_OUT' | 'FAILED';
  notificationId: string | null;
  skipReason: string | null;
}

export interface AnnouncementDto {
  id: string;
  title: string;
  messageBody: string;
  audienceScope: AnnouncementScope;
  batchId: string | null;
  batchName: string | null;
  category: AnnouncementCategory;
  scheduledFor: string;
  status: string;
  dispatchedAt: string | null;
  totalTargeted: number;
  sentCount: number;
  skippedInactiveCount: number;
  skippedOptOutCount: number;
  failedCount: number;
  recipients: AnnouncementRecipientDto[];
  createdAt: string;
}

export interface ScheduledReminderDto {
  id: string;
  reminderKind: 'TEST' | 'PENDING_ATTENDANCE' | 'CLASS' | 'UNRESOLVED_FEES';
  referenceId: string;
  batchId: string | null;
  studentId: string | null;
  targetDate: string;
  messageSummary: string;
  status: 'SCHEDULED' | 'PENDING_ACTION' | 'SENT' | 'SKIPPED' | 'CANCELLED';
  channel: string;
  dispatchedCount: number;
  createdAt: string;
}

export interface AnnouncementDispatchSummary {
  announcementsDispatched: number;
  sentCount: number;
  queuedCount: number;
  skippedCount: number;
  failedCount: number;
}

export interface ReminderEvaluationResult {
  evaluatedDate: string;
  testsReminded: number;
  pendingAttendanceReminded: number;
  upcomingClassesReminded: number;
  unresolvedFeesReminded: number;
  duplicatesSkipped: number;
  reminders: ScheduledReminderDto[];
}

export interface BatchOption {
  id: string;
  name: string;
  grade: string;
}

export interface StudentOption {
  id: string;
  fullName: string;
  admissionNumber: string;
}

export interface EnrollmentOption {
  studentId: string;
  studentName: string;
  admissionNumber: string;
}

interface PageResponse<T> {
  items: T[];
}

export function listSubjects(): Promise<SubjectDto[]> {
  return apiFetch<SubjectDto[]>('/api/v1/academics/subjects');
}

export function createSubject(payload: { code?: string; name: string }): Promise<SubjectDto> {
  return apiFetch<SubjectDto>('/api/v1/academics/subjects', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function listTests(batchId?: string): Promise<TestDto[]> {
  const qs = batchId ? `?batchId=${encodeURIComponent(batchId)}` : '';
  return apiFetch<TestDto[]>(`/api/v1/academics/tests${qs}`);
}

export function createTest(payload: {
  batchId: string;
  subjectName: string;
  title: string;
  testDate: string;
  maxMarks: number;
  passingMarks: number;
  gradingPolicy: GradingPolicy;
  publishImmediately: boolean;
}): Promise<TestDto> {
  return apiFetch<TestDto>('/api/v1/academics/tests', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function cancelTest(testId: string, reason: string): Promise<TestDto> {
  return apiFetch<TestDto>(`/api/v1/academics/tests/${encodeURIComponent(testId)}/cancel`, {
    method: 'POST',
    body: JSON.stringify({ reason }),
  });
}

export function listTestResults(testId: string): Promise<TestResultDto[]> {
  return apiFetch<TestResultDto[]>(`/api/v1/academics/tests/${encodeURIComponent(testId)}/results`);
}

export function recordTestResults(
  testId: string,
  payload: {
    publishTest?: boolean;
    notifyParents?: boolean;
    entries: Array<{
      studentId: string;
      attendanceStatus: TestAttendanceStatus;
      marksObtained: number | null;
      remarks?: string;
      revisionReason?: string;
    }>;
  }
): Promise<TestResultDto[]> {
  return apiFetch<TestResultDto[]>(`/api/v1/academics/tests/${encodeURIComponent(testId)}/results`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function notifyTestResults(testId: string): Promise<TestResultNotificationSummary> {
  return apiFetch<TestResultNotificationSummary>(
    `/api/v1/academics/tests/${encodeURIComponent(testId)}/notify-results`,
    { method: 'POST' }
  );
}

export function listTestRevisions(testId: string): Promise<TestResultRevisionDto[]> {
  return apiFetch<TestResultRevisionDto[]>(`/api/v1/academics/tests/${encodeURIComponent(testId)}/revisions`);
}

export function getAcademicAnalytics(batchId?: string): Promise<AcademicAnalyticsDto> {
  const qs = batchId ? `?batchId=${encodeURIComponent(batchId)}` : '';
  return apiFetch<AcademicAnalyticsDto>(`/api/v1/academics/analytics${qs}`);
}

export function listRemarks(studentId?: string): Promise<TutorRemarkDto[]> {
  const qs = studentId ? `?studentId=${encodeURIComponent(studentId)}` : '';
  return apiFetch<TutorRemarkDto[]>(`/api/v1/academics/remarks${qs}`);
}

export function createManualRemark(payload: {
  studentId: string;
  batchId?: string;
  remarkText: string;
  publishImmediately: boolean;
}): Promise<TutorRemarkDto> {
  return apiFetch<TutorRemarkDto>('/api/v1/academics/remarks', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function generateAiDraftRemark(payload: {
  studentId: string;
  batchId?: string;
}): Promise<TutorRemarkDto> {
  return apiFetch<TutorRemarkDto>('/api/v1/academics/remarks/ai-draft', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function reviewRemark(
  remarkId: string,
  payload: { approve: boolean; editedRemarkText?: string; rejectionReason?: string }
): Promise<TutorRemarkDto> {
  return apiFetch<TutorRemarkDto>(`/api/v1/academics/remarks/${encodeURIComponent(remarkId)}/review`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function sendRemarkToParent(remarkId: string): Promise<TutorRemarkDto> {
  return apiFetch<TutorRemarkDto>(`/api/v1/academics/remarks/${encodeURIComponent(remarkId)}/send-parent`, {
    method: 'POST',
  });
}

export function listAnnouncements(): Promise<AnnouncementDto[]> {
  return apiFetch<AnnouncementDto[]>('/api/v1/announcements');
}

export function createAnnouncement(payload: {
  title: string;
  messageBody: string;
  audienceScope: AnnouncementScope;
  batchId?: string;
  category: AnnouncementCategory;
  scheduledFor?: string;
  idempotencyKey?: string;
  dispatchNow: boolean;
}): Promise<AnnouncementDto> {
  return apiFetch<AnnouncementDto>('/api/v1/announcements', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function dispatchDueAnnouncements(): Promise<AnnouncementDispatchSummary> {
  return apiFetch<AnnouncementDispatchSummary>('/api/v1/announcements/dispatch-due', {
    method: 'POST',
  });
}

export function listScheduledReminders(): Promise<ScheduledReminderDto[]> {
  return apiFetch<ScheduledReminderDto[]>('/api/v1/announcements/reminders');
}

export function evaluateReminders(): Promise<ReminderEvaluationResult> {
  return apiFetch<ReminderEvaluationResult>('/api/v1/announcements/reminders/evaluate', {
    method: 'POST',
  });
}

export async function listAcademicBatchOptions(): Promise<BatchOption[]> {
  const page = await apiFetch<PageResponse<BatchOption>>('/api/v1/batches?page=0&size=100');
  return page.items ?? [];
}

export async function listAcademicStudentOptions(): Promise<StudentOption[]> {
  const page = await apiFetch<PageResponse<StudentOption>>('/api/v1/students?page=0&size=100');
  return page.items ?? [];
}

export function listBatchActiveStudents(batchId: string): Promise<EnrollmentOption[]> {
  return apiFetch<EnrollmentOption[]>(
    `/api/v1/batches/${encodeURIComponent(batchId)}/enrollments?status=ACTIVE`
  );
}
