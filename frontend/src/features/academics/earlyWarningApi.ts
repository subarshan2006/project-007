import { apiFetch } from '../../shared/api/apiClient';

export type AlertRuleType =
  | 'CONTINUOUS_ABSENCE'
  | 'REPEATED_LATE_ARRIVAL'
  | 'INCOMPLETE_HOMEWORK'
  | 'DECLINING_EXAM_MARKS';

export interface AlertConfigDto {
  continuousAbsenceDays: number;
  repeatedLateCount: number;
  incompleteHomeworkCount: number;
  marksDeclinePct: number;
  lookbackDays: number;
}

export interface StudentAlertDto {
  studentId: string;
  studentName: string;
  admissionNumber: string;
  ruleType: AlertRuleType;
  title: string;
  detail: string;
  metricValue: number;
  thresholdValue: number;
}

export function fetchEarlyWarningAlerts(): Promise<StudentAlertDto[]> {
  return apiFetch<StudentAlertDto[]>('/api/v1/early-warnings');
}

export function fetchEarlyWarningConfig(): Promise<AlertConfigDto> {
  return apiFetch<AlertConfigDto>('/api/v1/early-warnings/config');
}

export function updateEarlyWarningConfig(payload: AlertConfigDto): Promise<AlertConfigDto> {
  return apiFetch<AlertConfigDto>('/api/v1/early-warnings/config', {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}
