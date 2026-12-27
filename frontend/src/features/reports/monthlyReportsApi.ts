import { apiFetch, apiFetchBlob } from '../../shared/api/apiClient';

export interface MonthlyReportPreviewDto {
  studentId: string;
  studentName: string;
  admissionNumber: string;
  grade: string;
  batchName: string;
  reportingMonth: string;
  preferredLanguage: string;
  centreName: string;
  totalScheduledClasses: number;
  presentDays: number;
  absentDays: number;
  approvedLeaveDays: number;
  lateArrivals: number;
  attendancePercentage: number;
  attendanceDatesSummary: string[];
  unitTotals: Record<string, number>;
  subjectActivitiesSummary: string[];
  homeworkCompleted: number;
  homeworkPending: number;
  examSummaries: string[];
  tutorRemarks: string | null;
  nextMonthGoals: string | null;
  deliveryStatus: string;
}

export function previewMonthlyReport(params: {
  studentId: string;
  month?: string;
  tutorRemarks?: string;
  nextMonthGoals?: string;
}): Promise<MonthlyReportPreviewDto> {
  const qs = new URLSearchParams();
  if (params.month) qs.set('month', params.month);
  if (params.tutorRemarks) qs.set('tutorRemarks', params.tutorRemarks);
  if (params.nextMonthGoals) qs.set('nextMonthGoals', params.nextMonthGoals);
  const query = qs.toString();
  return apiFetch<MonthlyReportPreviewDto>(
    `/api/v1/monthly-reports/students/${encodeURIComponent(params.studentId)}/preview${query ? `?${query}` : ''}`
  );
}

export function generateBatchMonthlyReports(payload: {
  studentId?: string;
  batchId?: string;
  reportingMonth: string;
  tutorRemarks?: string;
  nextMonthGoals?: string;
  sendWhatsApp: boolean;
}): Promise<MonthlyReportPreviewDto[]> {
  return apiFetch<MonthlyReportPreviewDto[]>('/api/v1/monthly-reports/generate-batch', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function sendMonthlyReportWhatsApp(
  studentId: string,
  month?: string
): Promise<MonthlyReportPreviewDto> {
  const qs = month ? `?month=${encodeURIComponent(month)}` : '';
  return apiFetch<MonthlyReportPreviewDto>(
    `/api/v1/monthly-reports/students/${encodeURIComponent(studentId)}/send-whatsapp${qs}`,
    { method: 'POST' }
  );
}

export function downloadMonthlyReportPdf(params: {
  studentId: string;
  month?: string;
  tutorRemarks?: string;
  nextMonthGoals?: string;
}): Promise<{ blob: Blob; filename: string | null }> {
  const qs = new URLSearchParams();
  if (params.month) qs.set('month', params.month);
  if (params.tutorRemarks) qs.set('tutorRemarks', params.tutorRemarks);
  if (params.nextMonthGoals) qs.set('nextMonthGoals', params.nextMonthGoals);
  const query = qs.toString();
  return apiFetchBlob(
    `/api/v1/monthly-reports/students/${encodeURIComponent(params.studentId)}/pdf${query ? `?${query}` : ''}`
  );
}
