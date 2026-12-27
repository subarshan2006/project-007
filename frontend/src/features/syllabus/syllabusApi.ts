import { apiFetch } from '../../shared/api/apiClient';

export type EducationBoard = 'STATE_BOARD' | 'CBSE' | 'ICSE' | 'CUSTOM';
export type SyllabusStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED' | 'REVISION';

export interface SyllabusEntryDto {
  id: string;
  batchId: string;
  batchName: string;
  educationBoard: EducationBoard;
  subject: string;
  chapterName: string;
  topics: string | null;
  completionPct: number;
  status: SyllabusStatus;
  completedDate: string | null;
  revisionCount: number;
  lastRevisedAt: string | null;
  notes: string | null;
}

export interface SubjectProgressSummaryDto {
  subject: string;
  totalChapters: number;
  completedChapters: number;
  revisionChapters: number;
  completionPercentage: number;
}

export interface SyllabusOverviewDto {
  overallCompletionPercentage: number;
  subjectSummaries: SubjectProgressSummaryDto[];
  entries: SyllabusEntryDto[];
}

export function fetchSyllabusOverview(params?: {
  batchId?: string;
  board?: EducationBoard;
}): Promise<SyllabusOverviewDto> {
  const qs = new URLSearchParams();
  if (params?.batchId) qs.set('batchId', params.batchId);
  if (params?.board) qs.set('board', params.board);
  const query = qs.toString();
  return apiFetch<SyllabusOverviewDto>(`/api/v1/syllabus${query ? `?${query}` : ''}`);
}

export function createSyllabusChapter(payload: {
  batchId: string;
  educationBoard: EducationBoard;
  subject: string;
  chapterName: string;
  topics?: string;
  completionPct?: number;
  status?: SyllabusStatus;
  notes?: string;
}): Promise<SyllabusEntryDto> {
  return apiFetch<SyllabusEntryDto>('/api/v1/syllabus', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateSyllabusChapter(
  entryId: string,
  payload: {
    completionPct?: number;
    status?: SyllabusStatus;
    logRevision?: boolean;
    notes?: string;
  }
): Promise<SyllabusEntryDto> {
  return apiFetch<SyllabusEntryDto>(`/api/v1/syllabus/${encodeURIComponent(entryId)}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}
