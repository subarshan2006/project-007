import { apiFetch } from '../../shared/api/apiClient';

export interface StaffActivityRowDto {
  tutorProfileId: string;
  userId: string | null;
  fullName: string;
  status: string;
  assignedBatches: number;
  classesConducted: number;
  attendanceSubmitted: number;
  dailyStudySubmitted: number;
  pendingSubmissions: number;
  homeworkReviewed: number;
  testsManaged: number;
  averageSyllabusPct: number;
}

export interface MonthlyFinancialTrendDto {
  month: string;
  collectedRevenue: number;
  staffSalaries: number;
  operationalExpenses: number;
  operatingProfit: number;
}

export interface BusinessAnalyticsDto {
  fromDate: string;
  toDate: string;
  currencyCode: string;
  totalStudents: number;
  activeStudents: number;
  admissionsInRange: number;
  withdrawalsInRange: number;
  expectedRevenue: number;
  collectedRevenue: number;
  outstandingFees: number;
  staffSalaries: number;
  operationalExpenses: number;
  operatingProfit: number;
  monthlyTrends: MonthlyFinancialTrendDto[];
}

export interface ExpenseDto {
  id: string;
  category: string;
  title: string;
  amount: number;
  expenseDate: string;
  staffUserId: string | null;
  notes: string | null;
}

export function fetchStaffActivity(fromDate?: string, toDate?: string): Promise<StaffActivityRowDto[]> {
  const qs = new URLSearchParams();
  if (fromDate) qs.set('fromDate', fromDate);
  if (toDate) qs.set('toDate', toDate);
  const query = qs.toString();
  return apiFetch<StaffActivityRowDto[]>(`/api/v1/analytics/staff-activity${query ? `?${query}` : ''}`);
}

export function fetchBusinessAnalytics(fromDate?: string, toDate?: string): Promise<BusinessAnalyticsDto> {
  const qs = new URLSearchParams();
  if (fromDate) qs.set('fromDate', fromDate);
  if (toDate) qs.set('toDate', toDate);
  const query = qs.toString();
  return apiFetch<BusinessAnalyticsDto>(`/api/v1/analytics/business${query ? `?${query}` : ''}`);
}

export function fetchExpenses(fromDate?: string, toDate?: string): Promise<ExpenseDto[]> {
  const qs = new URLSearchParams();
  if (fromDate) qs.set('fromDate', fromDate);
  if (toDate) qs.set('toDate', toDate);
  const query = qs.toString();
  return apiFetch<ExpenseDto[]>(`/api/v1/expenses${query ? `?${query}` : ''}`);
}

export function createExpense(payload: {
  category: string;
  title: string;
  amount: number;
  expenseDate: string;
  notes?: string;
}): Promise<ExpenseDto> {
  return apiFetch<ExpenseDto>('/api/v1/expenses', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function deleteExpense(expenseId: string): Promise<void> {
  return apiFetch<void>(`/api/v1/expenses/${encodeURIComponent(expenseId)}`, {
    method: 'DELETE',
  });
}
