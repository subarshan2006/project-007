import { apiFetch, apiFetchBlob } from '../../shared/api/apiClient';

export type SessionUpdateMode = 'BATCH_WISE' | 'STUDENT_WISE' | 'IMAGE_SHEET' | 'MESSAGE_NLP' | 'VOICE';
export type SessionUpdateStatus = 'DRAFT' | 'DISPATCHED' | 'PARTIALLY_DISPATCHED';
export type SessionUpdateEntryStatus = 'PENDING' | 'QUEUED' | 'SENT' | 'FAILED' | 'SKIPPED';
export type DailyStudyVerificationStatus = 'DRAFT' | 'NEEDS_REVIEW' | 'VERIFIED';
export type DailyStudyInputMethod = 'MANUAL' | 'MESSAGE' | 'SCANNER' | 'VOICE';
export type StudentMatchStatus = 'MATCHED' | 'AMBIGUOUS' | 'UNMATCHED';

export interface DailyStudyActivity {
  subject: string;
  topic: string;
  quantity?: number | null;
  unit?: string | null;
  correctAnswers?: number | null;
  assignedQuantity?: number | null;
  pendingWork?: string | null;
  homework?: string | null;
}

export interface TodaySessionSummary {
  id: string;
  batchId: string;
  batchName: string;
  subject: string | null;
  sessionDate: string;
  startsAt: string;
  endsAt: string;
}

export interface SessionStudentRosterItem {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  parentLanguage: string;
  attendanceStatus: string | null;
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
  extractedStudentName: string | null;
  topics: string;
  sessionCovered: string;
  homework: string | null;
  tamilTopics: string | null;
  tamilSessionCovered: string | null;
  confidenceScore: number | null;
  deliveryStatus: SessionUpdateEntryStatus;
  notificationId: string | null;
  failureReason: string | null;
  activities?: DailyStudyActivity[];
  verificationStatus?: DailyStudyVerificationStatus;
  inputMethod?: DailyStudyInputMethod;
  remarks?: string | null;
}

export interface SessionUpdateDto {
  id: string;
  batchId: string | null;
  batchName: string | null;
  classSessionId: string | null;
  updateDate: string;
  mode: SessionUpdateMode;
  defaultTopics: string | null;
  defaultSummary: string | null;
  homework: string | null;
  status: SessionUpdateStatus;
  sentCount: number;
  failedCount: number;
  createdAt: string;
  entries: SessionUpdateEntryDto[];
}

export interface TamilPreviewDto {
  tamilTopics: string;
  tamilSessionCovered: string;
  tamilHomework: string;
  sampleMessage: string;
}

export interface ExtractedSheetRowDto {
  extractedStudentName: string;
  matchedStudentId: string | null;
  matchedStudentName: string | null;
  preferredLanguage: string;
  ocrConfidence: number | null;
  matchScore: number | null;
  topics: string;
  sessionCovered: string;
  tamilTopics: string | null;
  tamilSessionCovered: string | null;
  pageNumber?: number;
  lowConfidence?: boolean;
  ambiguousCandidates?: CandidateMatchDto[];
  activities?: DailyStudyActivity[];
}

export interface SheetExtractionResultDto {
  extractionMode: string;
  warning: string | null;
  rows: ExtractedSheetRowDto[];
  pageCount?: number;
  duplicateDetected?: boolean;
  duplicateNotice?: string | null;
  fileHashes?: string[];
}

export interface CandidateMatchDto {
  studentId: string;
  fullName: string;
  admissionNumber: string;
  preferredLanguage: string;
}

export interface ParsedStudentRecordDto {
  extractedStudentName: string;
  matchedStudentId: string | null;
  matchedStudentName: string | null;
  preferredLanguage: string;
  matchStatus: StudentMatchStatus;
  confidence: number;
  ambiguousCandidates: CandidateMatchDto[];
  activities: DailyStudyActivity[];
  remarks: string | null;
  homework: string | null;
  summaryTopics: string;
  summaryCovered: string;
  needsReview: boolean;
  warnings: string[];
}

export interface ParseMessageResponseDto {
  extractionMode: string;
  date: string;
  warning: string | null;
  records: ParsedStudentRecordDto[];
}

export interface AudioTranscriptionResponseDto {
  mode: string;
  transcript: string;
  detectedLanguage: string | null;
  warning: string | null;
}

export interface ParentMessagePreviewDto {
  studentId: string | null;
  studentName: string;
  preferredLanguage: string;
  messageText: string;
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
  saveAsDraft?: boolean;
  entries: Array<{
    studentId: string;
    extractedStudentName?: string;
    topics: string;
    sessionCovered: string;
    homework?: string;
    tamilTopics?: string;
    tamilSessionCovered?: string;
    confidenceScore?: number;
    activities?: DailyStudyActivity[];
    verificationStatus?: DailyStudyVerificationStatus;
    inputMethod?: DailyStudyInputMethod;
    remarks?: string;
  }>;
}): Promise<SessionUpdateDto> {
  return apiFetch<SessionUpdateDto>('/api/v1/session-updates/students', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function dispatchDailyStudyDraft(updateId: string): Promise<SessionUpdateDto> {
  return apiFetch<SessionUpdateDto>(`/api/v1/session-updates/${encodeURIComponent(updateId)}/dispatch-draft`, {
    method: 'POST',
  });
}

export function parseDailyStudyMessage(payload: {
  messageText: string;
  batchId?: string;
  updateDate?: string;
  defaultSubject?: string;
}): Promise<ParseMessageResponseDto> {
  return apiFetch<ParseMessageResponseDto>('/api/v1/session-updates/parse-message', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function transcribeDailyStudyAudio(
  audioBlob: Blob,
  languageHint?: string
): Promise<AudioTranscriptionResponseDto> {
  const form = new FormData();
  form.append('file', audioBlob, 'voice-study-note.webm');
  const qs = languageHint ? `?languageHint=${encodeURIComponent(languageHint)}` : '';
  return apiFetch<AudioTranscriptionResponseDto>(`/api/v1/session-updates/transcribe-audio${qs}`, {
    method: 'POST',
    body: form,
  });
}

export function previewDailyStudyParentMessages(payload: {
  updateDate?: string;
  entries: Array<{
    studentId?: string;
    studentName?: string;
    preferredLanguage?: string;
    activities?: DailyStudyActivity[];
    topics?: string;
    sessionCovered?: string;
    homework?: string;
    remarks?: string;
  }>;
}): Promise<ParentMessagePreviewDto[]> {
  return apiFetch<ParentMessagePreviewDto[]>('/api/v1/session-updates/preview-parent-messages', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function previewSessionUpdateTamil(payload: {
  topics: string;
  sessionCovered: string;
  homework?: string;
}): Promise<TamilPreviewDto> {
  return apiFetch<TamilPreviewDto>('/api/v1/session-updates/preview-tamil', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function extractSessionSheetImage(
  file: File,
  batchId?: string
): Promise<SheetExtractionResultDto> {
  return extractSessionSheetPages([file], batchId);
}

export function extractSessionSheetPages(
  files: Array<{ blob: Blob; fileName: string } | File>,
  batchId?: string
): Promise<SheetExtractionResultDto> {
  const form = new FormData();
  if (files.length === 1) {
    const f = files[0];
    if (f instanceof File) {
      form.append('file', f);
    } else {
      form.append('file', f.blob, f.fileName);
    }
  } else {
    files.forEach((f, idx) => {
      if (f instanceof File) {
        form.append('files', f);
      } else {
        form.append('files', f.blob, f.fileName || `page-${idx + 1}.jpg`);
      }
    });
  }
  const qs = batchId ? `?batchId=${encodeURIComponent(batchId)}` : '';
  return apiFetch<SheetExtractionResultDto>(`/api/v1/session-updates/extract-image${qs}`, {
    method: 'POST',
    body: form,
  });
}

export function downloadDailyStudyRegisterTemplate(
  batchId?: string,
  date?: string
): Promise<{ blob: Blob; filename: string | null }> {
  const qs = new URLSearchParams();
  if (batchId) qs.set('batchId', batchId);
  if (date) qs.set('date', date);
  return apiFetchBlob(`/api/v1/session-updates/register-template?${qs.toString()}`);
}
