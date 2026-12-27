import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { BusinessAndStaffAnalyticsView } from '../analytics/BusinessAndStaffAnalyticsView';
import { MeetingsWorkspaceView } from '../meetings/MeetingsWorkspaceView';
import { MonthlyReportsPanel } from '../reports/MonthlyReportsPanel';

function jsonResp(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Sprint F7 — Meetings, Business & Staff Analytics, and Monthly PDF Reports', () => {
  it('supports meetings approval, Admin P&L & expense logging, staff activity, and monthly student report preview', async () => {
    const fetchSpy = vi.fn(async (input: RequestInfo | URL) => {
      const url = typeof input === 'string' ? input : input.toString();
      if (url.includes('/api/v1/meetings/slots')) {
        return jsonResp([
          { id: 'sl-1', tutorUserId: 'u-1', dayOfWeek: 'SATURDAY', startTime: '10:00', endTime: '12:00', active: true },
        ]);
      }
      if (url.includes('/api/v1/meetings')) {
        return jsonResp([
          {
            id: 'm-1',
            studentId: 's-1',
            studentName: 'Subarshan',
            admissionNumber: 'ST001',
            tutorUserId: 'u-1',
            requestedBy: 'PARENT',
            scheduledDate: '2026-12-28',
            startTime: '17:00',
            endTime: '17:30',
            status: 'REQUESTED',
            agenda: 'Term 2 progress',
            privateNotes: 'Discuss Algebra speed',
          },
        ]);
      }
      if (url.includes('/api/v1/students')) {
        return jsonResp({
          items: [{ id: 's-1', admissionNumber: 'ST001', fullName: 'Subarshan', grade: '10', subjects: ['Maths'], joiningDate: '2026-01-01', monthlyFeeAmount: 1500, feeDueDay: 5, status: 'ACTIVE', guardians: [] }],
          page: 0,
          size: 100,
          totalItems: 1,
          totalPages: 1,
          hasNext: false,
        });
      }
      if (url.includes('/api/v1/analytics/staff-activity')) {
        return jsonResp([
          {
            tutorProfileId: 'tp-1',
            userId: 'u-1',
            fullName: 'Meera Tutor',
            status: 'ACTIVE',
            assignedBatches: 2,
            classesConducted: 18,
            attendanceSubmitted: 18,
            dailyStudySubmitted: 16,
            pendingSubmissions: 0,
            homeworkReviewed: 12,
            testsManaged: 2,
            averageSyllabusPct: 80.5,
          },
        ]);
      }
      if (url.includes('/api/v1/analytics/business')) {
        return jsonResp({
          fromDate: '2026-12-01',
          toDate: '2026-12-27',
          currencyCode: 'INR',
          totalStudents: 25,
          activeStudents: 24,
          admissionsInRange: 3,
          withdrawalsInRange: 1,
          expectedRevenue: 40000,
          collectedRevenue: 35000,
          outstandingFees: 5000,
          staffSalaries: 12000,
          operationalExpenses: 3000,
          operatingProfit: 20000,
          monthlyTrends: [{ month: '2026-12', collectedRevenue: 35000, staffSalaries: 12000, operationalExpenses: 3000, operatingProfit: 20000 }],
        });
      }
      if (url.includes('/api/v1/expenses')) {
        return jsonResp([
          { id: 'ex-1', category: 'SALARY', title: 'Dec Salary', amount: 12000, expenseDate: '2026-12-25', staffUserId: null, notes: null },
        ]);
      }
      if (url.includes('/api/v1/monthly-reports/students/s-1/preview')) {
        return jsonResp({
          studentId: 's-1',
          studentName: 'Subarshan',
          admissionNumber: 'ST001',
          grade: '10',
          batchName: 'Class 10 Maths',
          reportingMonth: '2026-12',
          preferredLanguage: 'ta',
          centreName: 'Apex Tuition',
          totalScheduledClasses: 20,
          presentDays: 19,
          absentDays: 1,
          approvedLeaveDays: 0,
          lateArrivals: 0,
          attendancePercentage: 95,
          attendanceDatesSummary: [],
          unitTotals: { sums: 140 },
          subjectActivitiesSummary: [],
          homeworkCompleted: 6,
          homeworkPending: 1,
          examSummaries: ['Algebra Test: 94/100 (94%)'],
          tutorRemarks: 'Consistent work',
          nextMonthGoals: 'Complete Trigonometry',
          deliveryStatus: 'GENERATED',
        });
      }
      return jsonResp({});
    });
    vi.stubGlobal('fetch', fetchSpy);

    const m = render(<MeetingsWorkspaceView />);
    await waitFor(() => {
      expect(screen.getByText(/Term 2 progress/i)).toBeTruthy();
      expect(screen.getByText(/10:00 – 12:00/)).toBeTruthy();
    });
    m.unmount();

    const a = render(<BusinessAndStaffAnalyticsView isAdmin={true} />);
    await waitFor(() => {
      expect(screen.getByText(/INR 20000.00/i)).toBeTruthy();
      expect(screen.getByText(/Dec Salary/i)).toBeTruthy();
    });
    fireEvent.click(screen.getByRole('button', { name: /Staff Activity/i }));
    await waitFor(() => {
      expect(screen.getByText('Meera Tutor')).toBeTruthy();
    });
    a.unmount();

    render(
      <MonthlyReportsPanel
        studentOptions={[{ id: 's-1', fullName: 'Subarshan', admissionNumber: 'ST001' }]}
        batchOptions={[{ id: 'b-1', name: 'Class 10 Maths' }]}
      />
    );
    fireEvent.click(screen.getByRole('button', { name: /Preview Report/i }));
    await waitFor(() => {
      expect(screen.getByText(/140 sums/i)).toBeTruthy();
      expect(screen.getByText(/Language: TA/i)).toBeTruthy();
    });
  });
});
