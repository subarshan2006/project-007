import { apiFetch } from '../../shared/api/apiClient';

export type NotificationStatus =
  | 'PENDING'
  | 'QUEUED'
  | 'SENT'
  | 'DELIVERED'
  | 'READ'
  | 'FAILED'
  | 'CANCELLED';

export type TemplateApprovalStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'REJECTED';

export type AttemptOutcome =
  | 'ACCEPTED'
  | 'TRANSIENT_FAILURE'
  | 'PERMANENT_FAILURE';

export type WhatsAppConnectionStatus =
  | 'DISCONNECTED'
  | 'CONNECTING'
  | 'QR_READY'
  | 'CONNECTED'
  | 'ERROR';

export interface WhatsAppSessionDto {
  status: WhatsAppConnectionStatus;
  phoneNumber?: string | null;
  displayName?: string | null;
  qrCodeDataUrl?: string | null;
  lastError?: string | null;
  bridgeEnabled: boolean;
  bridgeAvailable: boolean;
  deliveryMode: string;
  connectedAt?: string | null;
  updatedAt?: string | null;
}

export interface WhatsAppTestSendResponse {
  sent: boolean;
  recipientPhone: string;
  providerMessageId?: string | null;
  errorCode?: string | null;
  errorMessage?: string | null;
}

export interface QueueStudentMessagesSummary {
  requestedCount: number;
  queuedCount: number;
  failedCount: number;
  cancelledCount: number;
}

export interface NotificationTemplateDto {
  id: string;
  code: string;
  name: string;
  providerTemplateName: string;
  languageCode: string;
  eventType: string;
  bodyTemplate: string;
  approvalStatus: TemplateApprovalStatus;
  active: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface NotificationAttemptDto {
  id: string;
  attemptNumber: number;
  providerName: string;
  outcome: AttemptOutcome;
  httpStatus?: number | null;
  providerMessageId?: string | null;
  errorCode?: string | null;
  errorMessage?: string | null;
  attemptedAt: string;
}

export interface NotificationDto {
  id: string;
  templateId?: string | null;
  studentId: string;
  studentName: string;
  guardianId?: string | null;
  guardianName?: string | null;
  attendanceRecordId?: string | null;
  classSessionId?: string | null;
  referenceType?: string | null;
  referenceId?: string | null;
  channel: string;
  eventType: string;
  recipientPhone?: string | null;
  templateName?: string | null;
  languageCode: string;
  templateParams: string[];
  renderedMessage?: string | null;
  status: NotificationStatus;
  failureCode?: string | null;
  failureReason?: string | null;
  retryCount: number;
  maxRetries: number;
  nextAttemptAt?: string | null;
  providerMessageId?: string | null;
  sentAt?: string | null;
  deliveredAt?: string | null;
  readAt?: string | null;
  cancelledAt?: string | null;
  createdAt: string;
  attempts: NotificationAttemptDto[];
}

export interface DeliveryStatusCounts {
  pending: number;
  queued: number;
  sent: number;
  delivered: number;
  read: number;
  failed: number;
  cancelled: number;
}

export interface DeliveryDashboardResponse {
  whatsappEnabled: boolean;
  counts: DeliveryStatusCounts;
  items: NotificationDto[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}

export interface DispatchRunSummary {
  outboxEventsProcessed: number;
  notificationsCreated: number;
  deliveriesAttempted: number;
  sentCount: number;
  failedCount: number;
  scheduledRetryCount: number;
  cancelledCount: number;
}

export interface CreateTemplatePayload {
  code: string;
  name: string;
  providerTemplateName: string;
  languageCode?: string;
  eventType?: string;
  bodyTemplate: string;
  approvalStatus?: TemplateApprovalStatus;
  active?: boolean;
}

export interface UpdateTemplatePayload {
  name?: string;
  providerTemplateName?: string;
  bodyTemplate?: string;
  approvalStatus?: TemplateApprovalStatus;
  active?: boolean;
}

export function fetchDeliveryDashboard(params: {
  status?: NotificationStatus | '';
  studentId?: string;
  eventType?: string;
  page?: number;
  size?: number;
}): Promise<DeliveryDashboardResponse> {
  const qs = new URLSearchParams();
  if (params.status) qs.set('status', params.status);
  if (params.studentId) qs.set('studentId', params.studentId);
  if (params.eventType) qs.set('eventType', params.eventType);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 20));
  return apiFetch<DeliveryDashboardResponse>(`/api/v1/notifications?${qs.toString()}`);
}

export function dispatchPendingNotifications(): Promise<DispatchRunSummary> {
  return apiFetch<DispatchRunSummary>('/api/v1/notifications/dispatch-now', {
    method: 'POST',
  });
}

export function retryFailedNotification(notificationId: string): Promise<NotificationDto> {
  return apiFetch<NotificationDto>(`/api/v1/notifications/${notificationId}/retry`, {
    method: 'POST',
  });
}

export function fetchNotificationTemplates(): Promise<NotificationTemplateDto[]> {
  return apiFetch<NotificationTemplateDto[]>('/api/v1/notifications/templates');
}

export function createNotificationTemplate(
  payload: CreateTemplatePayload
): Promise<NotificationTemplateDto> {
  return apiFetch<NotificationTemplateDto>('/api/v1/notifications/templates', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateNotificationTemplate(
  templateId: string,
  payload: UpdateTemplatePayload
): Promise<NotificationTemplateDto> {
  return apiFetch<NotificationTemplateDto>(`/api/v1/notifications/templates/${templateId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function fetchWhatsAppSessionStatus(): Promise<WhatsAppSessionDto> {
  return apiFetch<WhatsAppSessionDto>('/api/v1/notifications/whatsapp/status');
}

export function connectWhatsAppQr(): Promise<WhatsAppSessionDto> {
  return apiFetch<WhatsAppSessionDto>('/api/v1/notifications/whatsapp/connect', {
    method: 'POST',
  });
}

export function disconnectWhatsAppQr(): Promise<WhatsAppSessionDto> {
  return apiFetch<WhatsAppSessionDto>('/api/v1/notifications/whatsapp/disconnect', {
    method: 'POST',
  });
}

export function sendWhatsAppTestMessage(payload: {
  recipientPhone: string;
  message: string;
}): Promise<WhatsAppTestSendResponse> {
  return apiFetch<WhatsAppTestSendResponse>('/api/v1/notifications/whatsapp/test-send', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function queueStudentWhatsAppMessages(payload: {
  studentIds: string[];
  message: string;
}): Promise<QueueStudentMessagesSummary> {
  return apiFetch<QueueStudentMessagesSummary>('/api/v1/notifications/queue-students', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export interface ChatbotReplyDto {
  senderPhone: string;
  guardianVerified: boolean;
  guardianName: string | null;
  studentId: string | null;
  studentName: string | null;
  command: string;
  replyText: string;
  tamilVoiceSummaryScript: string | null;
  handoverOpened: boolean;
}

export interface ChatbotHandoverDto {
  sessionId: string;
  guardianId: string;
  guardianName: string;
  guardianPhone: string;
  studentId: string | null;
  studentName: string | null;
  state: string;
  lastCommand: string | null;
  note: string | null;
  handoverOpen: boolean;
  updatedAt: string;
}

export interface StudentLeaveRequestDto {
  id: string;
  studentId: string;
  studentName: string;
  leaveDate: string;
  reason: string | null;
  status: string;
  createdAt: string;
}

export interface ChatbotInboxDto {
  openHandovers: ChatbotHandoverDto[];
  leaveRequests: StudentLeaveRequestDto[];
}

export function simulateParentChatbot(payload: {
  phone: string;
  messageText: string;
}): Promise<ChatbotReplyDto> {
  return apiFetch<ChatbotReplyDto>('/api/v1/chatbot/simulate', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchChatbotInbox(): Promise<ChatbotInboxDto> {
  return apiFetch<ChatbotInboxDto>('/api/v1/chatbot/inbox');
}

export function resolveChatbotHandover(sessionId: string, replyNote?: string): Promise<ChatbotHandoverDto> {
  return apiFetch<ChatbotHandoverDto>(`/api/v1/chatbot/handovers/${encodeURIComponent(sessionId)}/resolve`, {
    method: 'POST',
    body: JSON.stringify({ replyNote }),
  });
}
