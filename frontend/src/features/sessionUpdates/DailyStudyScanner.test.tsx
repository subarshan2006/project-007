import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { SessionUpdatesWorkspaceView } from './SessionUpdatesWorkspaceView';

function jsonResp(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Sprint F4 — Multi-Page Scanner & Duplicate Protections', () => {
  it('supports multi-page upload, rotate/crop controls, duplicate warning, and printable register PDF download', async () => {
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock-url'),
      revokeObjectURL: vi.fn(),
    });

    const fetchSpy = vi.fn(async (input: RequestInfo | URL) => {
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
          ],
          page: 0,
          size: 100,
          totalItems: 1,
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
          ],
        });
      }
      if (url.includes('/api/v1/session-updates/extract-image')) {
        return jsonResp({
          extractionMode: 'AI_VISION',
          warning: null,
          pageCount: 2,
          duplicateDetected: true,
          duplicateNotice: 'Duplicate sheet detected on page 1.',
          fileHashes: ['abc123'],
          rows: [
            {
              extractedStudentName: 'Subarshan',
              matchedStudentId: 's-1',
              matchedStudentName: 'Subarshan',
              preferredLanguage: 'en',
              ocrConfidence: 0.65,
              matchScore: 0.95,
              topics: 'Algebra',
              sessionCovered: '20 sums',
              tamilTopics: null,
              tamilSessionCovered: null,
              pageNumber: 1,
              lowConfidence: true,
              ambiguousCandidates: [],
              activities: [
                { subject: 'Mathematics', topic: 'Algebra', quantity: 20, unit: 'sums', correctAnswers: null, assignedQuantity: null, pendingWork: null, homework: null },
              ],
            },
          ],
        });
      }
      if (url.includes('/api/v1/session-updates/register-template')) {
        return new Response(new Blob(['%PDF-1.4']), {
          status: 200,
          headers: { 'Content-Type': 'application/pdf', 'Content-Disposition': 'attachment; filename="daily-study-register.pdf"' },
        });
      }
      return jsonResp([]);
    });
    vi.stubGlobal('fetch', fetchSpy);

    render(<SessionUpdatesWorkspaceView />);
    fireEvent.click(await screen.findByRole('button', { name: /Scanner Entry/i }));

    const fileInput = await screen.findByLabelText(/Upload handwritten study sheets/i);
    const f1 = new File(['img1'], 'page1.png', { type: 'image/png' });
    const f2 = new File(['img2'], 'page2.png', { type: 'image/png' });
    fireEvent.change(fileInput, { target: { files: [f1, f2] } });

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Page 1/i })).toBeTruthy();
      expect(screen.getByRole('button', { name: /Page 2/i })).toBeTruthy();
    });

    fireEvent.click(screen.getByRole('button', { name: /Rotate \(0°\)/i }));
    expect(screen.getByRole('button', { name: /Rotate \(90°\)/i })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: /Scan & Extract \(2\)/i }));
    await waitFor(() => {
      expect(screen.getByText(/Duplicate Document Warning/i)).toBeTruthy();
      expect(screen.getByDisplayValue('Algebra')).toBeTruthy();
    });

    fireEvent.click(screen.getByRole('button', { name: /Printable Register PDF/i }));
    await waitFor(() => {
      expect(fetchSpy.mock.calls.some(([u]) => String(u).includes('/register-template'))).toBe(true);
    });
  });
});
