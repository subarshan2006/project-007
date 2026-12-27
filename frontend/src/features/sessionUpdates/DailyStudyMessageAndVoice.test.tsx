import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { SessionUpdatesWorkspaceView } from './SessionUpdatesWorkspaceView';

function jsonResp(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Sprint F3 — Daily Study Message NLP, Voice & Parent Preview', () => {
  it('extracts multi-student message, resolves ambiguous student, previews parent WhatsApp, and saves draft', async () => {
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
              enrolledCount: 2,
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
        return jsonResp({
          items: [
            {
              id: 's-1',
              admissionNumber: 'ST001',
              fullName: 'Subarshan',
              grade: '10',
              subjects: ['Mathematics'],
              joiningDate: '2026-01-01',
              monthlyFeeAmount: 1500,
              feeDueDay: 5,
              status: 'ACTIVE',
              guardians: [{ id: 'g-1', fullName: 'Parent 1', phone: '9876543210', primaryContact: true, preferredLanguage: 'en' }],
            },
            {
              id: 's-2',
              admissionNumber: 'ST002',
              fullName: 'Arjun Kumar',
              grade: '10',
              subjects: ['Science'],
              joiningDate: '2026-01-01',
              monthlyFeeAmount: 1500,
              feeDueDay: 5,
              status: 'ACTIVE',
              guardians: [{ id: 'g-2', fullName: 'Parent 2', phone: '9876543211', primaryContact: true, preferredLanguage: 'ta' }],
            },
          ],
          page: 0,
          size: 100,
          totalItems: 2,
          totalPages: 1,
          hasNext: false,
        });
      }
      if (url.includes('/api/v1/session-updates/context')) {
        return jsonResp({
          date: '2026-12-27',
          todaySessions: [],
          batchRoster: [
            { studentId: 's-1', fullName: 'Subarshan', admissionNumber: 'ST001', parentLanguage: 'en', attendanceStatus: 'PRESENT' },
            { studentId: 's-2', fullName: 'Arjun Kumar', admissionNumber: 'ST002', parentLanguage: 'ta', attendanceStatus: 'PRESENT' },
          ],
        });
      }
      if (url.endsWith('/api/v1/session-updates')) {
        return jsonResp([]);
      }
      if (url.includes('/api/v1/session-updates/parse-message')) {
        return jsonResp({
          extractionMode: 'DETERMINISTIC_NLP',
          date: '2026-12-27',
          warning: null,
          records: [
            {
              extractedStudentName: 'Subarshan',
              matchedStudentId: 's-1',
              matchedStudentName: 'Subarshan',
              preferredLanguage: 'en',
              matchStatus: 'MATCHED',
              confidence: 0.95,
              ambiguousCandidates: [],
              activities: [
                { subject: 'Mathematics', topic: 'Algebra', quantity: 20, unit: 'sums', correctAnswers: null, assignedQuantity: null, pendingWork: null, homework: null },
                { subject: 'Mathematics', topic: 'Trigonometry', quantity: 10, unit: 'sums', correctAnswers: null, assignedQuantity: null, pendingWork: null, homework: null },
              ],
              remarks: null,
              homework: null,
              summaryTopics: 'Mathematics - Algebra, Mathematics - Trigonometry',
              summaryCovered: 'Algebra: 20 sums; Trigonometry: 10 sums',
              needsReview: false,
              warnings: [],
            },
            {
              extractedStudentName: 'Arjun',
              matchedStudentId: null,
              matchedStudentName: null,
              preferredLanguage: 'en',
              matchStatus: 'AMBIGUOUS',
              confidence: 0.55,
              ambiguousCandidates: [
                { studentId: 's-2', fullName: 'Arjun Kumar', admissionNumber: 'ST002', preferredLanguage: 'ta' },
                { studentId: 's-3', fullName: 'Arjun Raj', admissionNumber: 'ST003', preferredLanguage: 'en' },
              ],
              activities: [
                { subject: 'Science', topic: 'Chapters', quantity: 2, unit: 'chapters', correctAnswers: null, assignedQuantity: null, pendingWork: null, homework: null },
              ],
              remarks: null,
              homework: null,
              summaryTopics: 'Science - Chapters',
              summaryCovered: 'Chapters: 2 chapters',
              needsReview: true,
              warnings: ['Select exact student'],
            },
          ],
        });
      }
      if (url.includes('/api/v1/session-updates/preview-parent-messages')) {
        return jsonResp([
          {
            studentId: 's-1',
            studentName: 'Subarshan',
            preferredLanguage: 'en',
            messageText: "Today's Study Update\n\nStudent: Subarshan\nMathematics\n- Algebra: 20 sums\n- Trigonometry: 10 sums",
          },
        ]);
      }
      if (url.includes('/api/v1/session-updates/students') && init?.method === 'POST') {
        const parsed = JSON.parse(String(init.body));
        return jsonResp({
          id: 'u-1',
          batchId: 'b-1',
          batchName: 'Class 10 Maths',
          classSessionId: null,
          updateDate: '2026-12-27',
          mode: parsed.mode,
          defaultTopics: 'Mathematics - Algebra',
          defaultSummary: 'Algebra: 20 sums',
          homework: null,
          status: parsed.saveAsDraft ? 'DRAFT' : 'DISPATCHED',
          sentCount: parsed.saveAsDraft ? 0 : 2,
          failedCount: 0,
          createdAt: '2026-12-27T10:00:00Z',
          entries: [],
        });
      }
      return jsonResp({});
    });
    vi.stubGlobal('fetch', fetchSpy);

    render(<SessionUpdatesWorkspaceView />);
    const textarea = await screen.findByLabelText(/Daily study message input/i);
    fireEvent.change(textarea, {
      target: { value: 'Subarshan completed 20 sums in Algebra and 10 sums in Trigonometry.\nArjun studied 2 chapters in Science.' },
    });

    fireEvent.click(screen.getByRole('button', { name: /Extract Study Records/i }));

    await waitFor(() => {
      expect(screen.getByText(/Similar Names Found/i)).toBeTruthy();
    });

    // Send disabled until ambiguous student resolved
    const sendBtn = screen.getByRole('button', { name: /Confirm & Send to Parents/i }) as HTMLButtonElement;
    expect(sendBtn.disabled).toBe(true);

    // Click quick-pick ambiguous chip for Arjun Kumar
    fireEvent.click(screen.getByRole('button', { name: /Arjun Kumar \(#ST002\)/i }));
    expect(sendBtn.disabled).toBe(false);

    // Open Parent WhatsApp preview
    fireEvent.click(screen.getByRole('button', { name: /Preview Parent WhatsApp/i }));
    await waitFor(() => {
      expect(screen.getByText(/Parent WhatsApp Message Preview/i)).toBeTruthy();
      expect(screen.getByText(/Algebra: 20 sums/i)).toBeTruthy();
    });
    fireEvent.click(screen.getByRole('button', { name: /Close modal/i }));

    // Save draft
    fireEvent.click(screen.getByRole('button', { name: /Save Draft/i }));
    await waitFor(() => {
      expect(screen.getByText(/Saved .* Daily Study draft/i)).toBeTruthy();
    });

    // Switch to Voice Entry tab and verify voice transcript extraction UI renders cleanly
    fireEvent.click(screen.getByRole('button', { name: /Voice Entry/i }));
    const transcriptBox = await screen.findByLabelText(/Editable Speech Transcript/i);
    fireEvent.change(transcriptBox, {
      target: { value: 'Subarshan completed 20 Algebra problems' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Extract Structured Study Data/i }));
    await waitFor(() => {
      expect(screen.getByText(/Extracted 2 student record\(s\) from voice transcript/i)).toBeTruthy();
    });
  });
});
