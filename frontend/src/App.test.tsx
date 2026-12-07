import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import App from './App';

describe('TutorFlow Sprint 0 Foundation App', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('displays backend health UP and switches between Admin and Tutor modes', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue({
      ok: true,
      json: async () => ({
        status: 'UP',
        service: 'tutorflow-backend',
        profile: 'dev',
        utcTimestamp: '2026-12-07T13:15:00Z',
      }),
    } as Response);

    render(<App />);

    expect(screen.getByText('ADMIN MODE • Centre-Wide')).toBeInTheDocument();
    expect(document.documentElement.getAttribute('data-mode')).toBe('admin');

    await waitFor(() => {
      expect(screen.getByText('API UP')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /Tutor Mode/i }));

    expect(screen.getByText('TUTOR MODE • Assigned Only')).toBeInTheDocument();
    expect(document.documentElement.getAttribute('data-mode')).toBe('tutor');
  });

  it('shows clear offline state when backend is unavailable', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('Connection refused'));

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText('Offline')).toBeInTheDocument();
    });
    expect(screen.getByText('Connection refused')).toBeInTheDocument();
  });
});
