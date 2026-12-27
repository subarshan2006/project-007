package com.tutorflow.tenant.service;

import java.security.SecureRandom;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.tenant.domain.Tenant;
import com.tutorflow.tenant.domain.TenantSettings;
import com.tutorflow.tenant.domain.TenantStatus;
import com.tutorflow.tenant.repository.TenantRepository;
import com.tutorflow.tenant.repository.TenantSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Domain service owning tuition centre creation, lifecycle status, settings, and profile management.
 */
@Service
public class TenantService {

    private static final Pattern CENTRE_CODE_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9-]{2,48}[a-z0-9]$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final String CODE_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TenantRepository tenantRepository;
    private final TenantSettingsRepository tenantSettingsRepository;
    private final AuditRecorder auditRecorder;

    public TenantService(
            TenantRepository tenantRepository,
            TenantSettingsRepository tenantSettingsRepository,
            AuditRecorder auditRecorder
    ) {
        this.tenantRepository = tenantRepository;
        this.tenantSettingsRepository = tenantSettingsRepository;
        this.auditRecorder = auditRecorder;
    }

    /**
     * Registers a new isolated tuition centre workspace in {@link TenantStatus#PENDING_ACTIVATION}.
     */
    @Transactional
    public TenantProfileDto createPendingCentre(RegisterCentreCommand command) {
        String validTimezone = validateTimezone(command.timezone());
        String validCurrency = normalizeCurrency(command.currencyCode());

        String normalizedName = Tenant.normalizeName(command.centreName());
        String normalizedPhone = Tenant.normalizePhone(command.phone());
        if (normalizedName != null && normalizedPhone != null
                && tenantRepository.existsByNormalizedNameAndNormalizedPhone(normalizedName, normalizedPhone)) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "A tuition centre with the same name and phone number is already registered."
            );
        }

        String code = resolveCentreCode(command.centreCode(), command.centreName());

        Tenant tenant = new Tenant();
        tenant.setCode(code);
        tenant.setName(command.centreName().trim());
        tenant.setOwnerName(command.ownerFullName().trim());
        tenant.setContactEmail(command.contactEmail().trim().toLowerCase(Locale.ROOT));
        tenant.setPhone(command.phone().trim());
        tenant.setAddress(command.address().trim());
        tenant.setTimezone(validTimezone);
        tenant.setStatus(TenantStatus.PENDING_ACTIVATION);
        Tenant savedTenant = tenantRepository.save(tenant);

        TenantSettings settings = new TenantSettings();
        settings.setTenantId(savedTenant.getId());
        settings.setCurrencyCode(validCurrency);
        TenantSettings savedSettings = tenantSettingsRepository.save(settings);

        return TenantProfileDto.from(savedTenant, savedSettings);
    }

    @Transactional
    public void activateIfPending(UUID tenantId, UUID actorUserId) {
        Tenant tenant = requireTenant(tenantId);
        if (tenant.getStatus() == TenantStatus.SUSPENDED) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Suspended tuition centre cannot be activated.");
        }
        if (tenant.getStatus() == TenantStatus.PENDING_ACTIVATION) {
            Map<String, Object> before = Map.of("status", tenant.getStatus().name());
            tenant.setStatus(TenantStatus.ACTIVE);
            tenantRepository.save(tenant);
            auditRecorder.record(
                    tenantId,
                    actorUserId,
                    "CENTRE_ACTIVATED",
                    "TENANT",
                    tenantId.toString(),
                    before,
                    Map.of("status", TenantStatus.ACTIVE.name())
            );
        }
    }

    @Transactional(readOnly = true)
    public long countCentres() {
        return tenantRepository.count();
    }

    @Transactional(readOnly = true)
    public List<TenantProfileDto> listActiveCentres() {
        return tenantRepository.findByStatus(TenantStatus.ACTIVE).stream()
                .map(tenant -> TenantProfileDto.from(
                        tenant,
                        tenantSettingsRepository.findByTenantId(tenant.getId()).orElse(null)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<TenantProfileDto> findSummary(UUID tenantId) {
        return tenantRepository.findById(tenantId)
                .map(tenant -> TenantProfileDto.from(
                        tenant,
                        tenantSettingsRepository.findByTenantId(tenantId).orElse(null)
                ));
    }

    @Transactional(readOnly = true)
    public Optional<TenantProfileDto> findByCode(String code) {
        if (!StringUtils.hasText(code)) {
            return Optional.empty();
        }
        return tenantRepository.findByCodeIgnoreCase(code.trim())
                .map(tenant -> TenantProfileDto.from(
                        tenant,
                        tenantSettingsRepository.findByTenantId(tenant.getId()).orElse(null)
                ));
    }

    @Transactional(readOnly = true)
    public TenantProfileDto getCurrentCentre() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Tenant tenant = requireTenant(tenantId);
        TenantSettings settings = tenantSettingsRepository.findByTenantId(tenantId).orElse(null);
        return TenantProfileDto.from(tenant, settings);
    }

    @Transactional
    public TenantProfileDto updateCurrentCentre(UpdateCentreCommand command) {
        TenantContext context = TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
        UUID tenantId = context.tenantId();
        Tenant tenant = requireTenant(tenantId);
        TenantSettings settings = tenantSettingsRepository.findByTenantId(tenantId)
                .orElseGet(() -> {
                    TenantSettings created = new TenantSettings();
                    created.setTenantId(tenantId);
                    return created;
                });

        Map<String, Object> before = snapshot(tenant, settings);

        if (StringUtils.hasText(command.name())) {
            tenant.setName(command.name().trim());
        }
        if (StringUtils.hasText(command.ownerName())) {
            tenant.setOwnerName(command.ownerName().trim());
        }
        if (StringUtils.hasText(command.contactEmail())) {
            tenant.setContactEmail(command.contactEmail().trim().toLowerCase(Locale.ROOT));
        }
        if (StringUtils.hasText(command.phone())) {
            tenant.setPhone(command.phone().trim());
        }
        if (StringUtils.hasText(command.address())) {
            tenant.setAddress(command.address().trim());
        }
        if (StringUtils.hasText(command.timezone())) {
            tenant.setTimezone(validateTimezone(command.timezone()));
        }
        if (StringUtils.hasText(command.currencyCode())) {
            settings.setCurrencyCode(normalizeCurrency(command.currencyCode()));
        }
        if (StringUtils.hasText(command.attendanceLatePolicy())) {
            settings.setAttendanceLatePolicy(normalizeLatePolicy(command.attendanceLatePolicy()));
        }
        if (StringUtils.hasText(command.attendanceLeavePolicy())) {
            settings.setAttendanceLeavePolicy(normalizeLeavePolicy(command.attendanceLeavePolicy()));
        }
        if (command.whatsappEnabled() != null) {
            settings.setWhatsappEnabled(command.whatsappEnabled());
        }

        if (tenant.getNormalizedName() != null && tenant.getNormalizedPhone() != null
                && tenantRepository.existsByNormalizedNameAndNormalizedPhoneAndIdNot(
                        tenant.getNormalizedName(), tenant.getNormalizedPhone(), tenantId)) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Another tuition centre with the same name and phone number already exists."
            );
        }

        Tenant savedTenant = tenantRepository.save(tenant);
        TenantSettings savedSettings = tenantSettingsRepository.save(settings);

        auditRecorder.record(
                tenantId,
                context.userId(),
                "CENTRE_PROFILE_UPDATED",
                "TENANT",
                tenantId.toString(),
                before,
                snapshot(savedTenant, savedSettings)
        );

        return TenantProfileDto.from(savedTenant, savedSettings);
    }

    @Transactional
    public void updateTenantStatus(UUID tenantId, TenantStatus targetStatus, UUID actorUserId, String reason) {
        Tenant tenant = requireTenant(tenantId);
        TenantStatus previousStatus = tenant.getStatus();
        if (previousStatus == targetStatus) {
            return;
        }
        tenant.setStatus(targetStatus);
        tenantRepository.save(tenant);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", targetStatus.name());
        if (StringUtils.hasText(reason)) {
            after.put("reason", reason.trim());
        }
        auditRecorder.record(
                tenantId,
                actorUserId,
                "CENTRE_STATUS_CHANGED",
                "TENANT",
                tenantId.toString(),
                Map.of("status", previousStatus.name()),
                after
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditRecorder.AuditLogView> listCurrentCentreAuditLogs(int page, int size) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return auditRecorder.findTenantAuditLogs(tenantId, page, size);
    }

    private Tenant requireTenant(UUID tenantId) {
        return tenantRepository.findById(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre workspace not found."));
    }

    private String resolveCentreCode(String requestedCode, String centreName) {
        if (StringUtils.hasText(requestedCode)) {
            String candidate = requestedCode.trim().toLowerCase(Locale.ROOT);
            if (!CENTRE_CODE_PATTERN.matcher(candidate).matches()) {
                throw new ApiException(
                        ErrorCode.VALIDATION_ERROR,
                        "One or more request fields failed validation.",
                        null,
                        List.of(new GlobalExceptionHandler.FieldViolation(
                                "centreCode",
                                "Centre code must be 4-50 lowercase alphanumeric characters or hyphens."
                        ))
                );
            }
            if (tenantRepository.existsByCodeIgnoreCase(candidate)) {
                throw new ApiException(ErrorCode.CONFLICT, "Centre code '" + candidate + "' is already in use.");
            }
            return candidate;
        }

        String slug = centreName.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.length() < 3) {
            slug = "centre";
        }
        if (slug.length() > 40) {
            slug = slug.substring(0, 40).replaceAll("-+$", "");
        }
        String candidate = slug;
        if (!tenantRepository.existsByCodeIgnoreCase(candidate)) {
            return candidate;
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            String suffixed = slug + "-" + randomSuffix(4);
            if (!tenantRepository.existsByCodeIgnoreCase(suffixed)) {
                return suffixed;
            }
        }
        return slug + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private String validateTimezone(String rawTimezone) {
        if (!StringUtils.hasText(rawTimezone)) {
            return "Asia/Kolkata";
        }
        String trimmed = rawTimezone.trim();
        if (!ZoneId.getAvailableZoneIds().contains(trimmed)) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "timezone",
                            "Must be a valid IANA timezone identifier (e.g. Asia/Kolkata, UTC)."
                    ))
            );
        }
        return trimmed;
    }

    private String normalizeCurrency(String rawCurrency) {
        if (!StringUtils.hasText(rawCurrency)) {
            return "INR";
        }
        String upper = rawCurrency.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(upper).matches()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "currencyCode",
                            "Currency code must be a 3-letter ISO code (e.g. INR, USD)."
                    ))
            );
        }
        return upper;
    }

    private String normalizeLatePolicy(String rawPolicy) {
        String upper = rawPolicy.trim().toUpperCase(Locale.ROOT);
        if (!upper.equals("COUNT_AS_PRESENT") && !upper.equals("HALF_DAY") && !upper.equals("COUNT_AS_ABSENT")) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "attendanceLatePolicy",
                            "Must be COUNT_AS_PRESENT, HALF_DAY, or COUNT_AS_ABSENT."
                    ))
            );
        }
        return upper;
    }

    private String normalizeLeavePolicy(String rawPolicy) {
        String upper = rawPolicy.trim().toUpperCase(Locale.ROOT);
        if (!upper.equals("EXCLUDE_FROM_ABSENCE") && !upper.equals("COUNT_AS_ABSENT")) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "attendanceLeavePolicy",
                            "Must be EXCLUDE_FROM_ABSENCE or COUNT_AS_ABSENT."
                    ))
            );
        }
        return upper;
    }

    private static String randomSuffix(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private Map<String, Object> snapshot(Tenant tenant, TenantSettings settings) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", tenant.getName());
        map.put("ownerName", tenant.getOwnerName());
        map.put("contactEmail", tenant.getContactEmail());
        map.put("phone", tenant.getPhone());
        map.put("address", tenant.getAddress());
        map.put("timezone", tenant.getTimezone());
        map.put("status", tenant.getStatus().name());
        map.put("currencyCode", settings.getCurrencyCode());
        map.put("attendanceLatePolicy", settings.getAttendanceLatePolicy());
        map.put("attendanceLeavePolicy", settings.getAttendanceLeavePolicy());
        map.put("whatsappEnabled", settings.isWhatsappEnabled());
        return map;
    }

    public record RegisterCentreCommand(
            String centreName,
            String centreCode,
            String ownerFullName,
            String contactEmail,
            String phone,
            String address,
            String timezone,
            String currencyCode
    ) {
    }

    public record UpdateCentreCommand(
            String name,
            String ownerName,
            String contactEmail,
            String phone,
            String address,
            String timezone,
            String currencyCode,
            String attendanceLatePolicy,
            String attendanceLeavePolicy,
            Boolean whatsappEnabled
    ) {
        public UpdateCentreCommand(
                String name,
                String ownerName,
                String contactEmail,
                String phone,
                String address,
                String timezone,
                String currencyCode
        ) {
            this(name, ownerName, contactEmail, phone, address, timezone, currencyCode, null, null, null);
        }

        public UpdateCentreCommand(
                String name,
                String ownerName,
                String contactEmail,
                String phone,
                String address,
                String timezone,
                String currencyCode,
                String attendanceLatePolicy,
                String attendanceLeavePolicy
        ) {
            this(name, ownerName, contactEmail, phone, address, timezone, currencyCode,
                    attendanceLatePolicy, attendanceLeavePolicy, null);
        }
    }
}
