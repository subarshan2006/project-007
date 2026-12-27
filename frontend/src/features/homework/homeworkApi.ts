import { apiFetch } from '../../shared/api/apiClient';

export type HomeworkStatus = 'ASSIGNED' | 'COMPLETED' | 'PARTIALLY_COMPLETED' | 'PENDING' | 'OVERDUE';

export interface HomeworkSubmissionDto {
  id: string;
  homeworkId: string;
  studentId: string;
  studentName: string;
  admissionNumber: string;
  status: HomeworkStatus;
  tutorRemarks: string | null;
  completedAt: string | null;
  lastNotifiedAt: string | null;
}

export interface HomeworkAssignmentDto {
  id: string;
  batchId: string | null;
  batchName: string | null;
  studentId: string | null;
  studentName: string | null;
  subject: string;
  title: string;
  description: string | null;
  dueDate: string;
  overdue: boolean;
  notifyParents: boolean;
  totalStudents: number;
  completedCount: number;
  pendingCount: number;
  createdAt: string;
  submissions: HomeworkSubmissionDto[];
}

export function fetchHomework(params?: {
  batchId?: string;
  status?: HomeworkStatus;
}): Promise<HomeworkAssignmentDto[]> {
  const qs = new URLSearchParams();
  if (params?.batchId) qs.set('batchId', params.batchId);
  if (params?.status) qs.set('status', params.status);
  const query = qs.toString();
  return apiFetch<HomeworkAssignmentDto[]>(`/api/v1/homework${query ? `?${query}` : ''}`);
}

export function createHomework(payload: {
  batchId?: string;
  studentId?: string;
  subject: string;
  title: string;
  description?: string;
  dueDate: string;
  notifyParents: boolean;
}): Promise<HomeworkAssignmentDto> {
  return apiFetch<HomeworkAssignmentDto>('/api/v1/homework', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateHomeworkSubmission(
  submissionId: string,
  payload: {
    status: HomeworkStatus;
    tutorRemarks?: string;
    notifyParent: boolean;
  }
): Promise<HomeworkSubmissionDto> {
  return apiFetch<HomeworkSubmissionDto>(`/api/v1/homework/submissions/${encodeURIComponent(submissionId)}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}
