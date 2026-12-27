import { apiFetch, apiFetchBlob } from '../../shared/api/apiClient';
import { type AuditLogView, type PageResponse } from '../../shared/auth/authApi';

export type StudentStatus = 'ACTIVE' | 'INACTIVE' | 'ARCHIVED';
export type GuardianConsentStatus = 'NOT_ASKED' | 'OPTED_IN' | 'WITHDRAWN';
export type GuardianStatus = 'ACTIVE' | 'INACTIVE';
export type PreferredLanguage = 'en' | 'ta' | 'tanglish';
export type EducationBoard = 'TN_STATE' | 'CBSE' | 'ICSE' | 'CUSTOM';
export type GuardianRelationship =
  | 'MOTHER'
  | 'FATHER'
  | 'LEGAL_GUARDIAN'
  | 'GRANDPARENT'
  | 'SIBLING'
  | 'RELATIVE'
  | 'OTHER';

export interface LinkedGuardianSummary {
  guardianId: string;
  fullName: string;
  relationship: GuardianRelationship;
  primaryPhone: string;
  secondaryPhone?: string | null;
  email?: string | null;
  whatsappEnabled: boolean;
  whatsappNumber?: string | null;
  consentStatus: GuardianConsentStatus;
  consentUpdatedAt?: string | null;
  consentSource?: string | null;
  preferredLanguage: string;
  primaryContact: boolean;
  receivesNotifications: boolean;
  totalLinkedStudents: number;
}

export interface StudentDto {
  id: string;
  fullName: string;
  admissionNumber: string;
  schoolName?: string | null;
  educationBoard?: string | null;
  grade: string;
  subjects: string[];
  assignedTutorId?: string | null;
  joiningDate: string;
  dateOfBirth?: string | null;
  alternativeContactNumber?: string | null;
  preferredLanguage?: string | null;
  notificationPreferences?: Record<string, boolean>;
  status: StudentStatus;
  notes?: string | null;
  monthlyFeeAmount?: number | null;
  feeDueDay?: number | null;
  autoGenerateFee: boolean;
  deactivatedAt?: string | null;
  archivedAt?: string | null;
  rejoinedAt?: string | null;
  createdAt: string;
  updatedAt: string;
  guardians: LinkedGuardianSummary[];
}

export interface LinkedStudentBrief {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  grade: string;
  status: StudentStatus;
  relationship: GuardianRelationship;
  primaryContact: boolean;
  receivesNotifications: boolean;
}

export interface GuardianDto {
  id: string;
  fullName: string;
  primaryPhone: string;
  secondaryPhone?: string | null;
  email?: string | null;
  whatsappEnabled: boolean;
  whatsappNumber?: string | null;
  consentStatus: GuardianConsentStatus;
  consentUpdatedAt?: string | null;
  consentSource?: string | null;
  preferredLanguage: string;
  status: GuardianStatus;
  createdAt: string;
  updatedAt: string;
  students: LinkedStudentBrief[];
}

export interface ProfileHistoryItem {
  id: string;
  title: string;
  status: string;
  timestamp: string;
}

export interface DuplicateCandidate {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  grade: string;
  status: StudentStatus;
  matchedOn: string;
}

export interface ImportStudentsResponse {
  totalRows: number;
  createdCount: number;
  skippedDuplicatesCount: number;
  errorCount: number;
  createdStudents: StudentDto[];
  errors: Array<{ rowNumber: number; studentName: string; reason: string }>;
}

export interface StudentProfileResponse {
  student: StudentDto;
  guardians: LinkedGuardianSummary[];
  lifecycleHistory: AuditLogView[];
  batches: { sprintTarget: string; items: ProfileHistoryItem[] };
  attendance: {
    sprintTarget: string;
    totalSessions: number;
    presentCount: number;
    absentCount: number;
    lateCount: number;
    leaveCount: number;
    records: ProfileHistoryItem[];
  };
  dailyStudy?: {
    entriesCount: number;
    entries: ProfileHistoryItem[];
  };
  homework?: {
    totalCount: number;
    items: ProfileHistoryItem[];
  };
  fees: {
    sprintTarget: string;
    currencyCode: string;
    totalBilled: number;
    totalPaid: number;
    outstandingBalance: number;
    invoices: ProfileHistoryItem[];
  };
  academics: {
    sprintTarget: string;
    testsCount: number;
    results: ProfileHistoryItem[];
    remarks: ProfileHistoryItem[];
  };
  communications: {
    sprintTarget: string;
    notificationsCount: number;
    messages: ProfileHistoryItem[];
  };
}

export interface CreateGuardianPayload {
  fullName: string;
  primaryPhone: string;
  secondaryPhone?: string;
  email?: string;
  whatsappEnabled?: boolean;
  whatsappNumber?: string;
  consentStatus?: GuardianConsentStatus;
  consentSource?: string;
  preferredLanguage?: string;
}

export interface UpdateGuardianPayload extends Partial<CreateGuardianPayload> {
  status?: GuardianStatus;
}

export interface InitialGuardianAttachmentPayload {
  existingGuardianId?: string;
  newGuardian?: CreateGuardianPayload;
  relationship: GuardianRelationship;
  primaryContact?: boolean;
  receivesNotifications?: boolean;
}

export interface CreateStudentPayload {
  fullName: string;
  admissionNumber?: string;
  schoolName?: string;
  educationBoard?: string;
  grade: string;
  subjects: string[];
  assignedTutorId?: string;
  joiningDate: string;
  dateOfBirth?: string;
  alternativeContactNumber?: string;
  preferredLanguage?: string;
  notificationPreferences?: Record<string, boolean>;
  notes?: string;
  monthlyFeeAmount?: number;
  feeDueDay?: number;
  autoGenerateFee?: boolean;
  guardians?: InitialGuardianAttachmentPayload[];
}

export interface UpdateStudentPayload {
  fullName?: string;
  admissionNumber?: string;
  schoolName?: string;
  educationBoard?: string;
  grade?: string;
  subjects?: string[];
  assignedTutorId?: string;
  joiningDate?: string;
  dateOfBirth?: string;
  alternativeContactNumber?: string;
  preferredLanguage?: string;
  notificationPreferences?: Record<string, boolean>;
  notes?: string;
  monthlyFeeAmount?: number;
  feeDueDay?: number;
  autoGenerateFee?: boolean;
}

export function fetchStudents(params: {
  query?: string;
  status?: StudentStatus | '';
  grade?: string;
  subject?: string;
  batchId?: string;
  tutorId?: string;
  feeStatus?: string;
  scope?: 'ALL' | 'ASSIGNED';
  page?: number;
  size?: number;
}): Promise<PageResponse<StudentDto>> {
  const qs = new URLSearchParams();
  if (params.query?.trim()) qs.set('query', params.query.trim());
  if (params.status) qs.set('status', params.status);
  if (params.grade?.trim()) qs.set('grade', params.grade.trim());
  if (params.subject?.trim()) qs.set('subject', params.subject.trim());
  if (params.batchId) qs.set('batchId', params.batchId);
  if (params.tutorId) qs.set('tutorId', params.tutorId);
  if (params.feeStatus) qs.set('feeStatus', params.feeStatus);
  if (params.scope) qs.set('scope', params.scope);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 20));
  return apiFetch<PageResponse<StudentDto>>(`/api/v1/students?${qs.toString()}`);
}

export function findDuplicateStudents(params: {
  fullName?: string;
  phone?: string;
}): Promise<DuplicateCandidate[]> {
  const qs = new URLSearchParams();
  if (params.fullName?.trim()) qs.set('fullName', params.fullName.trim());
  if (params.phone?.trim()) qs.set('phone', params.phone.trim());
  return apiFetch<DuplicateCandidate[]>(`/api/v1/students/duplicates?${qs.toString()}`);
}

export function downloadStudentImportTemplate(
  format: 'csv' | 'xlsx'
): Promise<{ blob: Blob; filename: string | null }> {
  return apiFetchBlob(`/api/v1/students/import-template?format=${format}`);
}

export function importStudentsFile(
  file: File,
  skipDuplicates = true
): Promise<ImportStudentsResponse> {
  const form = new FormData();
  form.append('file', file);
  return apiFetch<ImportStudentsResponse>(
    `/api/v1/students/import?skipDuplicates=${String(skipDuplicates)}`,
    { method: 'POST', body: form }
  );
}

export function exportStudentsFile(params: {
  format: 'csv' | 'xlsx';
  query?: string;
  status?: StudentStatus | '';
  grade?: string;
  subject?: string;
  batchId?: string;
  tutorId?: string;
  feeStatus?: string;
  scope?: 'ALL' | 'ASSIGNED';
}): Promise<{ blob: Blob; filename: string | null }> {
  const qs = new URLSearchParams();
  qs.set('format', params.format);
  if (params.query?.trim()) qs.set('query', params.query.trim());
  if (params.status) qs.set('status', params.status);
  if (params.grade?.trim()) qs.set('grade', params.grade.trim());
  if (params.subject?.trim()) qs.set('subject', params.subject.trim());
  if (params.batchId) qs.set('batchId', params.batchId);
  if (params.tutorId) qs.set('tutorId', params.tutorId);
  if (params.feeStatus) qs.set('feeStatus', params.feeStatus);
  if (params.scope) qs.set('scope', params.scope);
  return apiFetchBlob(`/api/v1/students/export?${qs.toString()}`);
}

export function createStudent(
  payload: CreateStudentPayload,
  idempotencyKey?: string
): Promise<StudentDto> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  return apiFetch<StudentDto>('/api/v1/students', {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
  });
}

export function updateStudent(studentId: string, payload: UpdateStudentPayload): Promise<StudentDto> {
  return apiFetch<StudentDto>(`/api/v1/students/${studentId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function fetchStudentProfile(studentId: string): Promise<StudentProfileResponse> {
  return apiFetch<StudentProfileResponse>(`/api/v1/students/${studentId}/profile`);
}

export function deactivateStudent(studentId: string, reason?: string): Promise<StudentDto> {
  return apiFetch<StudentDto>(`/api/v1/students/${studentId}/deactivate`, {
    method: 'POST',
    body: JSON.stringify({ reason: reason || undefined }),
  });
}

export function archiveStudent(studentId: string, reason?: string): Promise<StudentDto> {
  return apiFetch<StudentDto>(`/api/v1/students/${studentId}/archive`, {
    method: 'POST',
    body: JSON.stringify({ reason: reason || undefined }),
  });
}

export function rejoinStudent(
  studentId: string,
  rejoinDate?: string,
  reason?: string
): Promise<StudentDto> {
  return apiFetch<StudentDto>(`/api/v1/students/${studentId}/rejoin`, {
    method: 'POST',
    body: JSON.stringify({
      rejoinDate: rejoinDate || undefined,
      reason: reason || undefined,
    }),
  });
}

export function fetchGuardians(params: {
  query?: string;
  consentStatus?: GuardianConsentStatus | '';
  whatsappEnabled?: '' | 'true' | 'false';
  page?: number;
  size?: number;
}): Promise<PageResponse<GuardianDto>> {
  const qs = new URLSearchParams();
  if (params.query?.trim()) qs.set('query', params.query.trim());
  if (params.consentStatus) qs.set('consentStatus', params.consentStatus);
  if (params.whatsappEnabled) qs.set('whatsappEnabled', params.whatsappEnabled);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 20));
  return apiFetch<PageResponse<GuardianDto>>(`/api/v1/guardians?${qs.toString()}`);
}

export function createGuardian(payload: CreateGuardianPayload): Promise<GuardianDto> {
  return apiFetch<GuardianDto>('/api/v1/guardians', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateGuardian(
  guardianId: string,
  payload: UpdateGuardianPayload
): Promise<GuardianDto> {
  return apiFetch<GuardianDto>(`/api/v1/guardians/${guardianId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function linkGuardianToStudent(
  studentId: string,
  payload: {
    guardianId: string;
    relationship: GuardianRelationship;
    primaryContact: boolean;
    receivesNotifications: boolean;
  }
): Promise<LinkedGuardianSummary> {
  return apiFetch<LinkedGuardianSummary>(`/api/v1/students/${studentId}/guardians`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateStudentGuardianLink(
  studentId: string,
  guardianId: string,
  payload: {
    relationship?: GuardianRelationship;
    primaryContact?: boolean;
    receivesNotifications?: boolean;
  }
): Promise<LinkedGuardianSummary> {
  return apiFetch<LinkedGuardianSummary>(`/api/v1/students/${studentId}/guardians/${guardianId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function unlinkGuardianFromStudent(studentId: string, guardianId: string): Promise<void> {
  return apiFetch<void>(`/api/v1/students/${studentId}/guardians/${guardianId}`, {
    method: 'DELETE',
  });
}
