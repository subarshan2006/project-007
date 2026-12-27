import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { EarlyWarningAlertsWidget } from '../academics/EarlyWarningAlertsWidget';
import { HomeworkWorkspaceView } from '../homework/HomeworkWorkspaceView';
import { SyllabusWorkspaceView } from '../syllabus/SyllabusWorkspaceView';

function jsonResp(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Sprint F5 — Homework, Syllabus & Early-Warning Alerts', () => {
  it('supports homework assignment, submission tracking, syllabus progress/revisions, and early-warning thresholds', async () => {
    const fetchSpy = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input.toString();
      if (url.includes('/api/v1/batches')) {
        return jsonResp({
          items: [
            {
              id: 'b-1',
              name: 'Class 10 Maths',
              grade: '10',
              subject: 'Mathematics',
              scheduleDays: ['MON'],
              startTime: '17:00',
              endTime: '18:30',
              capacity: 30,
              enrolledCount: 1,
              status: 'ACTIVE',
            },
          ],
          page: 0,
          size: 50,
          totalItems: 1,
          totalPages: 1,
          hasNext: false,
        });
      }
      if (url.includes('/api/v1/students')) {
        return jsonResp({ items: [], page: 0, size: 100, totalItems: 0, totalPages: 1, hasNext: false });
      }
      if (url.includes('/api/v1/homework') && (!init?.method || init.method === 'GET')) {
        return jsonResp([
          {
            id: 'hw-1',
            batchId: 'b-1',
            batchName: 'Class 10 Maths',
            studentId: null,
            studentName: null,
            subject: 'Mathematics',
            title: 'Algebra Ex 3.2',
            description: 'Complete sums 1 to 10',
            dueDate: '2026-12-30',
            overdue: false,
            notifyParents: true,
            totalStudents: 1,
            completedCount: 0,
            pendingCount: 1,
            createdAt: '2026-12-27T08:00:00Z',
            submissions: [
              {
                id: 'sub-1',
                homeworkId: 'hw-1',
                studentId: 's-1',
                studentName: 'Subarshan',
                admissionNumber: 'ST001',
                status: 'ASSIGNED',
                tutorRemarks: null,
                completedAt: null,
                lastNotifiedAt: null,
              },
            ],
          },
        ]);
      }
      if (url.includes('/api/v1/homework/submissions/sub-1')) {
        return jsonResp({
          id: 'sub-1',
          homeworkId: 'hw-1',
          studentId: 's-1',
          studentName: 'Subarshan',
          admissionNumber: 'ST001',
          status: 'COMPLETED',
          tutorRemarks: 'Neat work',
          completedAt: '2026-12-27T10:00:00Z',
          lastNotifiedAt: '2026-12-27T10:00:00Z',
        });
      }
      if (url.includes('/api/v1/syllabus') && (!init?.method || init.method === 'GET')) {
        return jsonResp({
          overallCompletionPercentage: 75,
          subjectSummaries: [
            { subject: 'Mathematics', totalChapters: 2, completedChapters: 1, revisionChapters: 1, completionPercentage: 75 },
          ],
          entries: [
            {
              id: 'syl-1',
              batchId: 'b-1',
              batchName: 'Class 10 Maths',
              educationBoard: 'STATE_BOARD',
              subject: 'Mathematics',
              chapterName: 'Quadratic Equations',
              topics: 'Factorization, Formula',
              completionPct: 50,
              status: 'IN_PROGRESS',
              completedDate: null,
              revisionCount: 0,
              lastRevisedAt: null,
              notes: null,
            },
          ],
        });
      }
      if (url.includes('/api/v1/early-warnings/config')) {
        return jsonResp({
          continuousAbsenceDays: 3,
          repeatedLateCount: 3,
          incompleteHomeworkCount: 3,
          marksDeclinePct: 15,
          lookbackDays: 30,
        });
      }
      if (url.includes('/api/v1/early-warnings')) {
        return jsonResp([
          {
            studentId: 's-1',
            studentName: 'Subarshan',
            admissionNumber: 'ST001',
            ruleType: 'CONTINUOUS_ABSENCE',
            title: 'Continuous absence',
            detail: '3 consecutive absent day(s) in recent sessions.',
            metricValue: 3,
            thresholdValue: 3,
          },
        ]);
      }
      return jsonResp({});
    });
    vi.stubGlobal('fetch', fetchSpy);

    const { unmount } = render(<HomeworkWorkspaceView />);
    await waitFor(() => {
      expect(screen.getAllByText('Algebra Ex 3.2').length).toBeGreaterThanOrEqual(1);
      expect(screen.getByText('Subarshan')).toBeTruthy();
    });
    fireEvent.change(screen.getByLabelText(/Status for Subarshan/i), { target: { value: 'COMPLETED' } });
    fireEvent.click(screen.getByRole('button', { name: /Notify Parent/i }));
    await waitFor(() => {
      expect(screen.getByText(/Updated Subarshan and notified parent/i)).toBeTruthy();
    });
    unmount();

    const syl = render(<SyllabusWorkspaceView />);
    await waitFor(() => {
      expect(screen.getByText('Quadratic Equations')).toBeTruthy();
      expect(screen.getAllByText('75%').length).toBeGreaterThanOrEqual(1);
    });
    syl.unmount();

    render(<EarlyWarningAlertsWidget isAdmin={true} />);
    await waitFor(() => {
      expect(screen.getByText(/Continuous absence/i)).toBeTruthy();
    });
    fireEvent.click(screen.getByRole('button', { name: /Configure Thresholds/i }));
    await waitFor(() => {
      expect(screen.getByText(/Early-Warning Threshold Rules/i)).toBeTruthy();
    });
  });
});
