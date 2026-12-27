import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ChatbotConsolePanel } from '../notifications/ChatbotConsolePanel';

function jsonResp(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('Sprint F6 — Fee Schedule & Parent Chatbot Console', () => {
  it('simulates verified parent commands and lists handover & leave inbox items', async () => {
    const fetchSpy = vi.fn(async (input: RequestInfo | URL) => {
      const url = typeof input === 'string' ? input : input.toString();
      if (url.includes('/api/v1/chatbot/inbox')) {
        return jsonResp({
          openHandovers: [
            {
              sessionId: 'cs-1',
              guardianId: 'g-1',
              guardianName: 'Lakshmi Devi',
              guardianPhone: '+919876543210',
              studentId: 's-1',
              studentName: 'Subarshan',
              state: 'MENU',
              lastCommand: 'CONTACT_TUTOR',
              note: 'Need timing adjustment',
              handoverOpen: true,
              updatedAt: '2026-12-27T10:00:00Z',
            },
          ],
          leaveRequests: [
            {
              id: 'lr-1',
              studentId: 's-1',
              studentName: 'Subarshan',
              leaveDate: '2026-12-28',
              reason: 'Family function',
              status: 'PENDING',
              createdAt: '2026-12-27T10:00:00Z',
            },
          ],
        });
      }
      if (url.includes('/api/v1/chatbot/simulate')) {
        return jsonResp({
          senderPhone: '+919876543210',
          guardianVerified: true,
          guardianName: 'Lakshmi Devi',
          studentId: 's-1',
          studentName: 'Subarshan',
          command: 'FEES',
          replyText: 'Subarshan — Total Pending Balance: INR 1500.00.',
          tamilVoiceSummaryScript: null,
          handoverOpened: false,
        });
      }
      return jsonResp({});
    });
    vi.stubGlobal('fetch', fetchSpy);

    render(<ChatbotConsolePanel />);

    await waitFor(() => {
      expect(screen.getByText(/Lakshmi Devi/i)).toBeTruthy();
      expect(screen.getByText(/Family function/i)).toBeTruthy();
    });

    fireEvent.change(screen.getByLabelText(/Simulate guardian phone/i), {
      target: { value: '+919876543210' },
    });
    fireEvent.change(screen.getByLabelText(/Simulate inbound message/i), {
      target: { value: '2' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Run Chatbot Command/i }));

    await waitFor(() => {
      expect(screen.getByText(/Total Pending Balance: INR 1500.00/i)).toBeTruthy();
      expect(screen.getByText(/Guardian Verified/i)).toBeTruthy();
    });
  });
});
