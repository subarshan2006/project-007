import { apiFetch } from '../../shared/api/apiClient';

export type SessionUpdateMode = 'BATCH_WISE' | 'STUDENT_WISE' | 'IMAGE_SHEET';
export type SessionUpdateStatus = 'DRAFT' | 'DISPATCHED' | 'PARTIALLY_DISPATCHED';
export type SessionUpdateEntryStatus = 'PENDING' | 'QUEUED' | 'SENT' | 'FAILED' | 'SKIPPED';

export interface TodaySessionSummary {
  id: string;
  batchId: string;
  batchName: string;
  subject?: string | null;
  sessionDate: string;
  startsAt: string;
  endsAt: string;
}

export interface SessionStudentRosterItem {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  parentLanguage: string;
  attendanceStatus?: string | null;
}

export interface SessionUpdateContextDto {
  date: string;
  todaySessions: TodaySessionSummary[];
  batchRoster: SessionStudentRosterItem[];
}

export interface SessionUpdateEntryDto {
  id: string;
  studentId: string;
  studentName: string;
  admissionNumber: string;
  extractedStudentName?: string | null;
  topics: string;
  sessionCovered: string;
  homework?: string | null;
  tamilTopics?: string | null;
  tamilSessionCovered?: string | null;
  confidenceScore?: number | null;
  deliveryStatus: SessionUpdateEntryStatus;
  notificationId?: string | null;
  failureReason?: string | null;
}

export interface SessionUpdateDto {
  id: string;
  batchId?: string | null;
  batchName?: string | null;
  classSessionId?: string | null;
  updateDate: string;
  mode: SessionUpdateMode;
  defaultTopics?: string | null;
  defaultSummary?: string | null;
  homework?: string | null;
  status: SessionUpdateStatus;
  sentCount: number;
  failedCount: number;
  createdAt: string;
  entries: SessionUpdateEntryDto[];
}

export interface ExtractedSheetRow {
  extractedStudentName: string;
  matchedStudentId?: string | null;
  matchedStudentName?: string | null;
  parentLanguage: string;
  ocrConfidence?: number | null;
  matchConfidence?: number | null;
  topics: string;
  sessionCovered: string;
  tamilTopics?: string | null;
  tamilSessionCovered?: string | null;
}

export interface ExtractionResult {
  extractionMode: string;
  warning?: string | null;
  rows: ExtractedSheetRow[];
}

export interface TamilPreviewDto {
  tamilTopics: string;
  tamilSessionCovered: string;
  tamilHomework: string;
  sampleMessage: string;
}

export function previewSessionUpdateTamil(payload: {
  topics?: string;
  sessionCovered?: string;
  homework?: string;
}): Promise<TamilPreviewDto> {
  return apiFetch<TamilPreviewDto>('/api/v1/session-updates/preview-tamil', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchSessionUpdateContext(params: {
  batchId?: string;
  classSessionId?: string;
  date?: string;
}): Promise<SessionUpdateContextDto> {
  const qs = new URLSearchParams();
  if (params.batchId) qs.set('batchId', params.batchId);
  if (params.classSessionId) qs.set('classSessionId', params.classSessionId);
  if (params.date) qs.set('date', params.date);
  return apiFetch<SessionUpdateContextDto>(`/api/v1/session-updates/context?${qs.toString()}`);
}

export function fetchRecentSessionUpdates(): Promise<SessionUpdateDto[]> {
  return apiFetch<SessionUpdateDto[]>('/api/v1/session-updates');
}

export function sendBatchSessionUpdate(payload: {
  batchId: string;
  classSessionId?: string;
  updateDate?: string;
  topics: string;
  sessionCovered: string;
  homework?: string;
  tamilTopics?: string;
  tamilSessionCovered?: string;
  studentIds?: string[];
}): Promise<SessionUpdateDto> {
  return apiFetch<SessionUpdateDto>('/api/v1/session-updates/batch', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function sendStudentSessionUpdates(payload: {
  batchId?: string;
  classSessionId?: string;
  updateDate?: string;
  mode: SessionUpdateMode;
  entries: Array<{
    studentId: string;
    extractedStudentName?: string;
    topics: string;
    sessionCovered: string;
    homework?: string;
    tamilTopics?: string;
    tamilSessionCovered?: string;
    confidenceScore?: number;
  }>;
}): Promise<SessionUpdateDto> {
  return apiFetch<SessionUpdateDto>('/api/v1/session-updates/students', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function extractSessionSheetImage(file: File, batchId?: string): Promise<ExtractionResult> {
  const formData = new FormData();
  formData.append('file', file);
  const qs = batchId ? `?batchId=${encodeURIComponent(batchId)}` : '';
  return apiFetch<ExtractionResult>(`/api/v1/session-updates/extract-image${qs}`, {
    method: 'POST',
    body: formData,
  });
}
