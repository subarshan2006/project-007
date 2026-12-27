import { apiFetch } from '../../shared/api/apiClient';

export interface MeetingDto {
  id: string;
  studentId: string;
  studentName: string;
  admissionNumber: string;
  tutorUserId: string | null;
  requestedBy: 'PARENT' | 'STAFF';
  scheduledDate: string;
  startTime: string;
  endTime: string;
  status: 'REQUESTED' | 'APPROVED' | 'RESCHEDULED' | 'REJECTED' | 'COMPLETED';
  agenda: string | null;
  privateNotes: string | null;
}

export interface MeetingSlotDto {
  id: string;
  tutorUserId: string;
  dayOfWeek: string;
  startTime: string;
  endTime: string;
  active: boolean;
}

export function fetchMeetings(status?: string): Promise<MeetingDto[]> {
  const qs = status ? `?status=${encodeURIComponent(status)}` : '';
  return apiFetch<MeetingDto[]>(`/api/v1/meetings${qs}`);
}

export function createMeeting(payload: {
  studentId: string;
  requestedBy?: 'PARENT' | 'STAFF';
  scheduledDate: string;
  startTime: string;
  endTime?: string;
  agenda?: string;
  privateNotes?: string;
  sendReminder?: boolean;
}): Promise<MeetingDto> {
  return apiFetch<MeetingDto>('/api/v1/meetings', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateMeeting(
  meetingId: string,
  payload: {
    status?: string;
    scheduledDate?: string;
    startTime?: string;
    endTime?: string;
    privateNotes?: string;
    sendNotification?: boolean;
  }
): Promise<MeetingDto> {
  return apiFetch<MeetingDto>(`/api/v1/meetings/${encodeURIComponent(meetingId)}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function fetchMeetingSlots(): Promise<MeetingSlotDto[]> {
  return apiFetch<MeetingSlotDto[]>('/api/v1/meetings/slots');
}

export function createMeetingSlot(payload: {
  dayOfWeek: string;
  startTime: string;
  endTime: string;
}): Promise<MeetingSlotDto> {
  return apiFetch<MeetingSlotDto>('/api/v1/meetings/slots', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}
