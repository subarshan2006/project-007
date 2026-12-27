package com.tutorflow.fee.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.fee.domain.AdjustmentType;
import com.tutorflow.fee.domain.BillingFrequency;
import com.tutorflow.fee.domain.DiscountType;
import com.tutorflow.fee.domain.FeeInvoice;
import com.tutorflow.fee.domain.FeeStructure;
import com.tutorflow.fee.domain.InvoiceItem;
import com.tutorflow.fee.domain.InvoiceStatus;
import com.tutorflow.fee.domain.PaymentAdjustment;
import com.tutorflow.fee.domain.ProrationPolicy;
import com.tutorflow.fee.domain.StudentFeeDiscount;
import com.tutorflow.fee.repository.FeeInvoiceRepository;
import com.tutorflow.fee.repository.FeeStructureRepository;
import com.tutorflow.fee.repository.InvoiceItemRepository;
import com.tutorflow.fee.repository.PaymentAdjustmentRepository;
import com.tutorflow.fee.repository.StudentFeeDiscountRepository;
import com.tutorflow.notification.service.ChatbotFeePort;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentFeeFilterPort;
import com.tutorflow.student.service.StudentFeeRegistrationPort;
import com.tutorflow.student.service.StudentFeeTabPort;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.Holiday;
import com.tutorflow.timetable.repository.HolidayRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Owns Sprint 7 fee structures, student discounts/exemptions, decimal monthly & custom billing,
 * mid-period proration & rate changes, holiday due-date adjustments, late-fee application,
 * and Student Profile / Dashboard fee read models.
 */
@Service
public class FeeBillingService implements StudentFeeTabPort, StudentFeeRegistrationPort, StudentFeeFilterPort, ChatbotFeePort {

    private static final BigDecimal HUNDRED = new BigDecimal("100.00");

    private final FeeStructureRepository feeStructureRepository;
    private final StudentFeeDiscountRepository discountRepository;
    private final FeeInvoiceRepository invoiceRepository;
    private final InvoiceItemRepository itemRepository;
    private final PaymentAdjustmentRepository adjustmentRepository;
    private final BatchService batchService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final HolidayRepository holidayRepository;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public FeeBillingService(
            FeeStructureRepository feeStructureRepository,
            StudentFeeDiscountRepository discountRepository,
            FeeInvoiceRepository invoiceRepository,
            InvoiceItemRepository itemRepository,
            PaymentAdjustmentRepository adjustmentRepository,
            BatchService batchService,
            StudentService studentService,
            TenantService tenantService,
            HolidayRepository holidayRepository,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.feeStructureRepository = feeStructureRepository;
        this.discountRepository = discountRepository;
        this.invoiceRepository = invoiceRepository;
        this.itemRepository = itemRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.batchService = batchService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.holidayRepository = holidayRepository;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    // --- Fee Structures ---

    @Transactional(readOnly = true)
    public List<FeeDtos.FeeStructureDto> listFeeStructures() {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<FeeStructure> structures = feeStructureRepository.findByTenantIdOrderByActiveDescEffectiveFromDesc(tenantId);
        Set<UUID> batchIds = structures.stream()
                .map(FeeStructure::getBatchId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, batchIds);
        return structures.stream()
                .map(fs -> FeeDtos.FeeStructureDto.from(
                        fs,
                        fs.getBatchId() != null ? batchNames.getOrDefault(fs.getBatchId(), "Batch") : null
                ))
                .toList();
    }

    @Transactional
    public FeeDtos.FeeStructureDto createFeeStructure(CreateFeeStructureCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.effectiveTo() != null && cmd.effectiveTo().isBefore(cmd.effectiveFrom())) {
            throw validationError("effectiveTo", "Effective end date cannot precede start date.");
        }
        if (cmd.batchId() != null) {
            Map<UUID, String> found = batchService.findBatchNamesByIds(tenantId, List.of(cmd.batchId()));
            if (!found.containsKey(cmd.batchId())) {
                throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Batch not found in current centre.");
            }
        }

        FeeStructure fs = new FeeStructure();
        fs.setTenantId(tenantId);
        fs.setBatchId(cmd.batchId());
        fs.setCode(cmd.code().trim().toUpperCase(Locale.ROOT));
        fs.setName(cmd.name().trim());
        fs.setBillingFrequency(cmd.billingFrequency() != null ? cmd.billingFrequency() : BillingFrequency.MONTHLY);
        fs.setAmount(scaleMoney(cmd.amount()));
        fs.setDueDayOfMonth(cmd.dueDayOfMonth() != null ? clampDueDay(cmd.dueDayOfMonth()) : 10);
        fs.setEffectiveFrom(cmd.effectiveFrom());
        fs.setEffectiveTo(cmd.effectiveTo());
        fs.setProrationPolicy(cmd.prorationPolicy() != null ? cmd.prorationPolicy() : ProrationPolicy.PRO_RATA_DAILY);
        fs.setLateFeeAmount(cmd.lateFeeAmount() != null ? scaleMoney(cmd.lateFeeAmount()) : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        fs.setLateFeeGraceDays(cmd.lateFeeGraceDays() != null ? Math.max(cmd.lateFeeGraceDays(), 0) : 5);
        fs.setActive(cmd.active() == null || cmd.active());

        FeeStructure saved = feeStructureRepository.save(fs);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "FEE_STRUCTURE_CREATED",
                "FEE_STRUCTURE",
                saved.getId().toString(),
                null,
                Map.of("code", saved.getCode(), "amount", saved.getAmount().toPlainString())
        );
        String batchName = saved.getBatchId() != null
                ? batchService.findBatchNamesByIds(tenantId, List.of(saved.getBatchId())).get(saved.getBatchId())
                : null;
        return FeeDtos.FeeStructureDto.from(saved, batchName);
    }

    @Transactional
    public FeeDtos.FeeStructureDto updateFeeStructure(UUID structureId, UpdateFeeStructureCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        FeeStructure fs = feeStructureRepository.findByIdAndTenantId(structureId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Fee structure not found."));

        if (StringUtils.hasText(cmd.name())) {
            fs.setName(cmd.name().trim());
        }
        if (cmd.amount() != null) {
            fs.setAmount(scaleMoney(cmd.amount()));
        }
        if (cmd.dueDayOfMonth() != null) {
            fs.setDueDayOfMonth(clampDueDay(cmd.dueDayOfMonth()));
        }
        if (cmd.effectiveFrom() != null) {
            fs.setEffectiveFrom(cmd.effectiveFrom());
        }
        if (cmd.effectiveTo() != null) {
            fs.setEffectiveTo(cmd.effectiveTo());
        }
        if (fs.getEffectiveTo() != null && fs.getEffectiveTo().isBefore(fs.getEffectiveFrom())) {
            throw validationError("effectiveTo", "Effective end date cannot precede start date.");
        }
        if (cmd.prorationPolicy() != null) {
            fs.setProrationPolicy(cmd.prorationPolicy());
        }
        if (cmd.lateFeeAmount() != null) {
            fs.setLateFeeAmount(scaleMoney(cmd.lateFeeAmount()));
        }
        if (cmd.lateFeeGraceDays() != null) {
            fs.setLateFeeGraceDays(Math.max(cmd.lateFeeGraceDays(), 0));
        }
        if (cmd.active() != null) {
            fs.setActive(cmd.active());
        }

        FeeStructure saved = feeStructureRepository.save(fs);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "FEE_STRUCTURE_UPDATED",
                "FEE_STRUCTURE",
                saved.getId().toString(),
                null,
                Map.of("amount", saved.getAmount().toPlainString(), "active", saved.isActive())
        );
        String batchName = saved.getBatchId() != null
                ? batchService.findBatchNamesByIds(tenantId, List.of(saved.getBatchId())).get(saved.getBatchId())
                : null;
        return FeeDtos.FeeStructureDto.from(saved, batchName);
    }

    // --- Discounts & Exemptions ---

    @Transactional(readOnly = true)
    public List<FeeDtos.StudentFeeDiscountDto> listDiscounts(UUID studentIdFilter) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<StudentFeeDiscount> list = studentIdFilter != null
                ? discountRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentIdFilter)
                : discountRepository.findByTenantIdOrderByActiveDescCreatedAtDesc(tenantId);
        return hydrateDiscounts(tenantId, list);
    }

    @Transactional
    public FeeDtos.StudentFeeDiscountDto createDiscount(CreateDiscountCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        studentService.requireStudentBrief(cmd.studentId());
        if (cmd.effectiveTo() != null && cmd.effectiveTo().isBefore(cmd.effectiveFrom())) {
            throw validationError("effectiveTo", "Effective end date cannot precede start date.");
        }
        if (cmd.batchId() != null) {
            Map<UUID, String> batchNames = batchService.findBatchNamesByIds(tenantId, List.of(cmd.batchId()));
            if (!batchNames.containsKey(cmd.batchId())) {
                throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Batch not found.");
            }
        }
        BigDecimal value = cmd.discountType() == DiscountType.EXEMPTION
                ? HUNDRED
                : scaleMoney(cmd.discountValue());
        if (cmd.discountType() == DiscountType.PERCENTAGE && value.compareTo(HUNDRED) > 0) {
            throw validationError("discountValue", "Percentage discount cannot exceed 100.00%.");
        }

        StudentFeeDiscount discount = new StudentFeeDiscount();
        discount.setTenantId(tenantId);
        discount.setStudentId(cmd.studentId());
        discount.setBatchId(cmd.batchId());
        discount.setDiscountType(cmd.discountType());
        discount.setDiscountValue(value);
        discount.setReason(cmd.reason().trim());
        discount.setEffectiveFrom(cmd.effectiveFrom());
        discount.setEffectiveTo(cmd.effectiveTo());
        discount.setActive(true);

        StudentFeeDiscount saved = discountRepository.save(discount);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "STUDENT_FEE_DISCOUNT_CREATED",
                "STUDENT_FEE_DISCOUNT",
                saved.getId().toString(),
                null,
                Map.of(
                        "studentId", saved.getStudentId().toString(),
                        "type", saved.getDiscountType().name(),
                        "value", saved.getDiscountValue().toPlainString()
                )
        );
        return hydrateDiscounts(tenantId, List.of(saved)).getFirst();
    }

    @Transactional
    public FeeDtos.StudentFeeDiscountDto deactivateDiscount(UUID discountId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        StudentFeeDiscount d = discountRepository.findByIdAndTenantId(discountId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Discount not found."));
        d.setActive(false);
        StudentFeeDiscount saved = discountRepository.save(d);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "STUDENT_FEE_DISCOUNT_DEACTIVATED",
                "STUDENT_FEE_DISCOUNT",
                saved.getId().toString(),
                null,
                Map.of("active", false)
        );
        return hydrateDiscounts(tenantId, List.of(saved)).getFirst();
    }

    // --- Monthly Billing Generation ---

    @Transactional
    public FeeDtos.MonthlyBillingRunSummary generateMonthlyInvoices(String billingMonthRaw, LocalDate overrideIssueDate) {
        TenantContext ctx = requireContext();
        return generateMonthlyInvoicesForTenant(ctx.tenantId(), ctx.userId(), billingMonthRaw, overrideIssueDate);
    }

    @Transactional
    public FeeDtos.MonthlyBillingRunSummary generateMonthlyInvoicesForTenant(
            UUID tenantId,
            UUID actorUserId,
            String billingMonthRaw,
            LocalDate overrideIssueDate
    ) {
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));
        YearMonth ym = parseBillingMonth(billingMonthRaw);
        LocalDate monthStart = ym.atDay(1);
        LocalDate monthEnd = ym.atEndOfMonth();
        LocalDate issueDate = overrideIssueDate != null ? overrideIssueDate : todayInZone(centre.timezone());

        List<StudentService.BillingStudentBrief> activeStudents =
                studentService.findActiveBillingStudentsForTenant(tenantId, monthEnd);
        List<BatchService.BillingEnrollmentBrief> enrollments =
                batchService.findEnrollmentsOverlappingPeriod(tenantId, monthStart, monthEnd);
        List<FeeStructure> structures = feeStructureRepository.findByTenantIdAndActiveTrue(tenantId).stream()
                .filter(fs -> fs.getBillingFrequency() == BillingFrequency.MONTHLY
                        && !fs.getEffectiveFrom().isAfter(monthEnd)
                        && (fs.getEffectiveTo() == null || !fs.getEffectiveTo().isBefore(monthStart)))
                .toList();
        List<StudentFeeDiscount> activeDiscounts = discountRepository.findByTenantIdAndActiveTrue(tenantId).stream()
                .filter(d -> !d.getEffectiveFrom().isAfter(monthEnd)
                        && (d.getEffectiveTo() == null || !d.getEffectiveTo().isBefore(monthStart)))
                .toList();

        Map<UUID, List<BatchService.BillingEnrollmentBrief>> enrollmentsByStudent = enrollments.stream()
                .collect(Collectors.groupingBy(BatchService.BillingEnrollmentBrief::studentId));
        Map<UUID, List<StudentFeeDiscount>> discountsByStudent = activeDiscounts.stream()
                .collect(Collectors.groupingBy(StudentFeeDiscount::getStudentId));
        Map<UUID, List<FeeStructure>> structuresByBatch = new HashMap<>();
        List<FeeStructure> centreWideStructures = new ArrayList<>();
        for (FeeStructure fs : structures) {
            if (fs.getBatchId() != null) {
                structuresByBatch.computeIfAbsent(fs.getBatchId(), k -> new ArrayList<>()).add(fs);
            } else {
                centreWideStructures.add(fs);
            }
        }

        // Preload tenant holidays around monthEnd + 15 days for holiday due-date adjustments
        List<Holiday> holidays = holidayRepository.findByTenantIdAndHolidayDateBetweenOrderByHolidayDateAsc(
                tenantId, monthStart, monthEnd.plusDays(15)
        );

        long seqBase = invoiceRepository.countByTenantId(tenantId);
        int skippedAlreadyBilled = 0;
        int skippedNoApplicableFee = 0;
        BigDecimal totalAmountBilled = zero();
        List<FeeDtos.InvoiceDto> created = new ArrayList<>();

        for (StudentService.BillingStudentBrief student : activeStudents) {
            if (invoiceRepository.findByTenantIdAndStudentIdAndBillingMonthAndCustomFalse(
                    tenantId, student.studentId(), ym.toString()).isPresent()) {
                skippedAlreadyBilled++;
                continue;
            }

            List<BatchService.BillingEnrollmentBrief> stuEnrollments =
                    enrollmentsByStudent.getOrDefault(student.studentId(), List.of());
            List<StudentFeeDiscount> stuDiscounts =
                    discountsByStudent.getOrDefault(student.studentId(), List.of());

            List<PendingLineItem> lineItems = computeStudentMonthlyLines(
                    ym, monthStart, monthEnd, student, stuEnrollments,
                    structuresByBatch, centreWideStructures, stuDiscounts
            );
            if (lineItems.isEmpty()) {
                skippedNoApplicableFee++;
                continue;
            }

            int dueDay = resolveDueDayForLines(student, lineItems, structures);
            LocalDate originalDueDate = ym.atDay(dueDay);
            Set<UUID> billedBatchIds = lineItems.stream()
                    .map(PendingLineItem::batchId)
                    .filter(id -> id != null)
                    .collect(Collectors.toSet());
            LocalDate adjustedDueDate = adjustDueDateForHolidays(originalDueDate, billedBatchIds, holidays);

            BigDecimal subtotal = lineItems.stream()
                    .map(PendingLineItem::grossAmount)
                    .reduce(zero(), BigDecimal::add);
            BigDecimal discountTotal = lineItems.stream()
                    .map(PendingLineItem::discountAmount)
                    .reduce(zero(), BigDecimal::add);

            // Apply student-wide discounts (batchId == null) on remaining amount after batch discounts
            BigDecimal remainingAfterBatchDiscount = subtotal.subtract(discountTotal).max(zero());
            BigDecimal studentWideDiscount = computeDiscountAmount(
                    remainingAfterBatchDiscount,
                    stuDiscounts.stream().filter(d -> d.getBatchId() == null).toList()
            );
            discountTotal = discountTotal.add(studentWideDiscount).min(subtotal);

            BigDecimal netTotal = subtotal.subtract(discountTotal).max(zero());
            seqBase++;
            String invoiceNum = "INV-" + ym.toString().replace("-", "") + "-" + String.format("%04d", seqBase);

            FeeInvoice inv = new FeeInvoice();
            inv.setTenantId(tenantId);
            inv.setStudentId(student.studentId());
            inv.setInvoiceNumber(invoiceNum);
            inv.setBillingMonth(ym.toString());
            inv.setCustom(false);
            inv.setIssueDate(issueDate);
            inv.setOriginalDueDate(originalDueDate);
            inv.setDueDate(adjustedDueDate);
            inv.setAdjustedForHoliday(!adjustedDueDate.equals(originalDueDate));
            inv.setCurrencyCode(centre.currencyCode());
            inv.setSubtotalAmount(subtotal);
            inv.setDiscountAmount(discountTotal);
            inv.setLateFeeAmount(zero());
            inv.setWaivedAmount(zero());
            inv.setTotalAmount(netTotal);
            inv.setPaidAmount(zero());
            inv.setRefundedAmount(zero());
            inv.setBalanceAmount(netTotal);
            if (netTotal.compareTo(BigDecimal.ZERO) == 0) {
                inv.setStatus(InvoiceStatus.WAIVED);
                inv.setNotes("100% exempted/discounted during monthly billing.");
            } else {
                inv.setStatus(issueDate.isAfter(adjustedDueDate) ? InvoiceStatus.OVERDUE : InvoiceStatus.ISSUED);
            }

            FeeInvoice savedInv = invoiceRepository.saveAndFlush(inv);
            List<InvoiceItem> itemEntities = new ArrayList<>();
            for (PendingLineItem pli : lineItems) {
                InvoiceItem ii = new InvoiceItem();
                ii.setTenantId(tenantId);
                ii.setInvoiceId(savedInv.getId());
                ii.setFeeStructureId(pli.feeStructureId());
                ii.setBatchId(pli.batchId());
                ii.setDescription(pli.description());
                ii.setQuantity(pli.quantity());
                ii.setUnitAmount(pli.unitAmount());
                ii.setDiscountAmount(pli.discountAmount());
                ii.setLineTotal(pli.grossAmount().subtract(pli.discountAmount()).max(zero()));
                ii.setPeriodStart(pli.periodStart());
                ii.setPeriodEnd(pli.periodEnd());
                itemEntities.add(ii);
            }
            itemRepository.saveAll(itemEntities);

            totalAmountBilled = totalAmountBilled.add(netTotal);
            created.add(FeeDtos.InvoiceDto.from(
                    savedInv,
                    student.fullName(),
                    student.admissionNumber(),
                    itemEntities.stream().map(FeeDtos.InvoiceItemDto::from).toList(),
                    List.of()
            ));
        }

        if (!created.isEmpty() || actorUserId != null) {
            auditRecorder.record(
                    tenantId,
                    actorUserId,
                    "MONTHLY_INVOICES_GENERATED",
                    "FEE_INVOICE",
                    ym.toString(),
                    null,
                    Map.of(
                            "billingMonth", ym.toString(),
                            "invoicesCreated", created.size(),
                            "totalAmountBilled", totalAmountBilled.toPlainString()
                    )
            );
        }

        return new FeeDtos.MonthlyBillingRunSummary(
                ym.toString(),
                activeStudents.size(),
                created.size(),
                skippedAlreadyBilled,
                skippedNoApplicableFee,
                totalAmountBilled,
                created
        );
    }

    @Override
    @Transactional
    public void ensureInitialMonthlyInvoiceForStudent(
            UUID tenantId,
            UUID actorUserId,
            UUID studentId,
            BigDecimal monthlyFeeAmount,
            Integer feeDueDay,
            LocalDate joiningDate
    ) {
        if (monthlyFeeAmount == null || monthlyFeeAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
        if (centre == null) {
            return;
        }
        LocalDate today = todayInZone(centre.timezone());
        LocalDate anchor = joiningDate != null && joiningDate.isAfter(today) ? joiningDate : today;
        YearMonth targetYm = YearMonth.from(anchor);

        if (invoiceRepository.findByTenantIdAndStudentIdAndBillingMonthAndCustomFalse(
                tenantId, studentId, targetYm.toString()).isPresent()) {
            return;
        }

        int dueDay = clampDueDay(feeDueDay != null
                ? feeDueDay
                : (joiningDate != null ? joiningDate.getDayOfMonth() : 10));
        LocalDate originalDueDate = targetYm.atDay(dueDay);
        List<Holiday> holidays = holidayRepository.findByTenantIdAndHolidayDateBetweenOrderByHolidayDateAsc(
                tenantId, originalDueDate, originalDueDate.plusDays(15)
        );
        LocalDate adjustedDueDate = adjustDueDateForHolidays(originalDueDate, Set.of(), holidays);

        BigDecimal netTotal = scaleMoney(monthlyFeeAmount);
        long seq = invoiceRepository.countByTenantId(tenantId) + 1;
        String invoiceNum = "INV-" + targetYm.toString().replace("-", "") + "-" + String.format("%04d", seq);

        FeeInvoice inv = new FeeInvoice();
        inv.setTenantId(tenantId);
        inv.setStudentId(studentId);
        inv.setInvoiceNumber(invoiceNum);
        inv.setBillingMonth(targetYm.toString());
        inv.setCustom(false);
        inv.setIssueDate(today);
        inv.setOriginalDueDate(originalDueDate);
        inv.setDueDate(adjustedDueDate);
        inv.setAdjustedForHoliday(!adjustedDueDate.equals(originalDueDate));
        inv.setCurrencyCode(centre.currencyCode());
        inv.setSubtotalAmount(netTotal);
        inv.setDiscountAmount(zero());
        inv.setLateFeeAmount(zero());
        inv.setWaivedAmount(zero());
        inv.setTotalAmount(netTotal);
        inv.setPaidAmount(zero());
        inv.setRefundedAmount(zero());
        inv.setBalanceAmount(netTotal);
        inv.setStatus(today.isAfter(adjustedDueDate) ? InvoiceStatus.OVERDUE : InvoiceStatus.ISSUED);

        FeeInvoice savedInv = invoiceRepository.saveAndFlush(inv);

        InvoiceItem item = new InvoiceItem();
        item.setTenantId(tenantId);
        item.setInvoiceId(savedInv.getId());
        item.setDescription("Monthly Tuition Fee (" + targetYm + ")");
        item.setQuantity(BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP));
        item.setUnitAmount(netTotal);
        item.setDiscountAmount(zero());
        item.setLineTotal(netTotal);
        item.setPeriodStart(maxDate(targetYm.atDay(1), joiningDate != null ? joiningDate : targetYm.atDay(1)));
        item.setPeriodEnd(targetYm.atEndOfMonth());
        itemRepository.save(item);

        auditRecorder.record(
                tenantId,
                actorUserId,
                "STUDENT_INITIAL_INVOICE_CREATED",
                "FEE_INVOICE",
                savedInv.getId().toString(),
                null,
                Map.of(
                        "studentId", studentId.toString(),
                        "invoiceNumber", invoiceNum,
                        "amount", netTotal.toPlainString(),
                        "dueDate", adjustedDueDate.toString()
                )
        );
    }

    @Transactional
    public FeeDtos.InvoiceDto createCustomInvoice(CreateCustomInvoiceCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        StudentDtos.StudentBrief student = studentService.requireStudentBrief(cmd.studentId());
        if (cmd.items() == null || cmd.items().isEmpty()) {
            throw validationError("items", "At least one invoice line item is required.");
        }

        LocalDate issueDate = cmd.issueDate() != null ? cmd.issueDate() : todayInZone(centre.timezone());
        LocalDate originalDue = cmd.dueDate();
        List<Holiday> holidays = holidayRepository.findByTenantIdAndHolidayDateBetweenOrderByHolidayDateAsc(
                tenantId, originalDue, originalDue.plusDays(15)
        );
        Set<UUID> batchIds = cmd.items().stream()
                .map(CustomInvoiceItemInput::batchId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        LocalDate adjustedDue = adjustDueDateForHolidays(originalDue, batchIds, holidays);

        BigDecimal subtotal = zero();
        List<InvoiceItem> items = new ArrayList<>();
        for (CustomInvoiceItemInput line : cmd.items()) {
            BigDecimal qty = line.quantity() != null && line.quantity().compareTo(BigDecimal.ZERO) > 0
                    ? line.quantity()
                    : BigDecimal.ONE;
            BigDecimal unitAmt = scaleMoney(line.unitAmount());
            BigDecimal lineTotal = scaleMoney(qty.multiply(unitAmt));
            subtotal = subtotal.add(lineTotal);

            InvoiceItem ii = new InvoiceItem();
            ii.setTenantId(tenantId);
            ii.setBatchId(line.batchId());
            ii.setDescription(line.description().trim());
            ii.setQuantity(qty.setScale(4, RoundingMode.HALF_UP));
            ii.setUnitAmount(unitAmt);
            ii.setDiscountAmount(zero());
            ii.setLineTotal(lineTotal);
            ii.setPeriodStart(issueDate);
            ii.setPeriodEnd(adjustedDue);
            items.add(ii);
        }

        BigDecimal discount = cmd.discountAmount() != null ? scaleMoney(cmd.discountAmount()).min(subtotal) : zero();
        BigDecimal total = subtotal.subtract(discount).max(zero());

        long seq = invoiceRepository.countByTenantId(tenantId) + 1;
        String invoiceNum = "CINV-" + YearMonth.from(issueDate).toString().replace("-", "") + "-" + String.format("%04d", seq);

        FeeInvoice inv = new FeeInvoice();
        inv.setTenantId(tenantId);
        inv.setStudentId(student.id());
        inv.setInvoiceNumber(invoiceNum);
        inv.setBillingMonth(YearMonth.from(issueDate).toString());
        inv.setCustom(true);
        inv.setIssueDate(issueDate);
        inv.setOriginalDueDate(originalDue);
        inv.setDueDate(adjustedDue);
        inv.setAdjustedForHoliday(!adjustedDue.equals(originalDue));
        inv.setCurrencyCode(centre.currencyCode());
        inv.setSubtotalAmount(subtotal);
        inv.setDiscountAmount(discount);
        inv.setLateFeeAmount(zero());
        inv.setWaivedAmount(zero());
        inv.setTotalAmount(total);
        inv.setPaidAmount(zero());
        inv.setRefundedAmount(zero());
        inv.setBalanceAmount(total);
        inv.setStatus(total.compareTo(BigDecimal.ZERO) == 0
                ? InvoiceStatus.WAIVED
                : issueDate.isAfter(adjustedDue) ? InvoiceStatus.OVERDUE : InvoiceStatus.ISSUED);
        inv.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);

        FeeInvoice savedInv = invoiceRepository.saveAndFlush(inv);
        for (InvoiceItem ii : items) {
            ii.setInvoiceId(savedInv.getId());
        }
        itemRepository.saveAll(items);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "CUSTOM_INVOICE_CREATED",
                "FEE_INVOICE",
                savedInv.getId().toString(),
                null,
                Map.of("invoiceNumber", savedInv.getInvoiceNumber(), "totalAmount", total.toPlainString())
        );
        return FeeDtos.InvoiceDto.from(
                savedInv,
                student.fullName(),
                student.admissionNumber(),
                items.stream().map(FeeDtos.InvoiceItemDto::from).toList(),
                List.of()
        );
    }

    // --- Invoice Listing, Overdue Refresh & Late Fees ---

    @Transactional(readOnly = true)
    public PageResponse<FeeDtos.InvoiceDto> listInvoices(
            InvoiceStatus statusFilter,
            UUID studentIdFilter,
            String billingMonthFilter,
            int page,
            int size
    ) {
        return listInvoices(statusFilter, studentIdFilter, billingMonthFilter, null, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<FeeDtos.InvoiceDto> listInvoices(
            InvoiceStatus statusFilter,
            UUID studentIdFilter,
            String billingMonthFilter,
            String queryFilter,
            int page,
            int size
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "issueDate", "createdAt")
        );

        Set<UUID> matchedStudentIds = null;
        if (StringUtils.hasText(queryFilter)) {
            String q = queryFilter.trim().toLowerCase(Locale.ROOT);
            matchedStudentIds = studentService.findAllStudentsSummaryForTenant(tenantId).stream()
                    .filter(s -> s.fullName().toLowerCase(Locale.ROOT).contains(q)
                            || s.admissionNumber().toLowerCase(Locale.ROOT).contains(q))
                    .map(StudentService.ReportStudentBrief::studentId)
                    .collect(Collectors.toSet());
            if (matchedStudentIds.isEmpty()) {
                return PageResponse.from(Page.empty(pageable));
            }
        }
        final Set<UUID> queryStudentIds = matchedStudentIds;

        Specification<FeeInvoice> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            if (studentIdFilter != null) {
                predicates.add(cb.equal(root.get("studentId"), studentIdFilter));
            }
            if (queryStudentIds != null) {
                predicates.add(root.get("studentId").in(queryStudentIds));
            }
            if (StringUtils.hasText(billingMonthFilter)) {
                predicates.add(cb.equal(root.get("billingMonth"), billingMonthFilter.trim()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<FeeInvoice> invPage = invoiceRepository.findAll(spec, pageable);
        List<FeeDtos.InvoiceDto> hydrated = hydrateInvoices(tenantId, invPage.getContent());
        return new PageResponse<>(
                hydrated,
                invPage.getNumber(),
                invPage.getSize(),
                invPage.getTotalElements(),
                invPage.getTotalPages(),
                invPage.hasNext(),
                invPage.hasPrevious()
        );
    }

    @Transactional(readOnly = true)
    public FeeDtos.InvoiceDto getInvoice(UUID invoiceId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        FeeInvoice inv = invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Invoice not found."));
        return hydrateInvoices(tenantId, List.of(inv)).getFirst();
    }

    @Transactional
    public int refreshOverdueAndApplyLateFees(LocalDate overrideAsOfDate) {
        TenantContext ctx = requireContext();
        return refreshOverdueAndApplyLateFeesForTenant(ctx.tenantId(), ctx.userId(), overrideAsOfDate);
    }

    @Transactional
    public int refreshOverdueAndApplyLateFeesForTenant(UUID tenantId, UUID actorUserId, LocalDate overrideAsOfDate) {
        TenantProfileDto centre = tenantService.findSummary(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tuition centre not found."));
        LocalDate asOfDate = overrideAsOfDate != null ? overrideAsOfDate : todayInZone(centre.timezone());

        List<FeeInvoice> openInvoices = invoiceRepository.findByTenantIdAndStatusInOrderByDueDateAsc(
                tenantId,
                List.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE)
        );
        if (openInvoices.isEmpty()) {
            return 0;
        }

        List<FeeStructure> activeStructures = feeStructureRepository.findByTenantIdAndActiveTrue(tenantId);
        int updatedCount = 0;
        for (FeeInvoice inv : openInvoices) {
            if (inv.getBalanceAmount().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            if (!asOfDate.isAfter(inv.getDueDate())) {
                continue;
            }
            boolean changed = false;
            if (inv.getStatus() != InvoiceStatus.OVERDUE) {
                inv.setStatus(InvoiceStatus.OVERDUE);
                changed = true;
            }

            // Apply late fee once per invoice if past dueDate + graceDays and not already adjusted
            boolean alreadyHasLateFee = adjustmentRepository
                    .findByTenantIdAndInvoiceIdOrderByCreatedAtDesc(tenantId, inv.getId())
                    .stream()
                    .anyMatch(a -> a.getAdjustmentType() == AdjustmentType.LATE_FEE);

            if (!alreadyHasLateFee && inv.getLateFeeAmount().compareTo(BigDecimal.ZERO) == 0) {
                List<InvoiceItem> invItems = itemRepository.findByTenantIdAndInvoiceIdOrderByCreatedAtAsc(tenantId, inv.getId());
                Optional<FeeStructure> matchingStructure = findLateFeeStructure(invItems, activeStructures);
                if (matchingStructure.isPresent()) {
                    FeeStructure fs = matchingStructure.get();
                    if (fs.getLateFeeAmount().compareTo(BigDecimal.ZERO) > 0
                            && asOfDate.isAfter(inv.getDueDate().plusDays(fs.getLateFeeGraceDays()))) {
                        BigDecimal feeAmt = scaleMoney(fs.getLateFeeAmount());
                        inv.setLateFeeAmount(inv.getLateFeeAmount().add(feeAmt));
                        recomputeInvoiceTotalsAndStatus(inv, asOfDate);

                        PaymentAdjustment adj = new PaymentAdjustment();
                        adj.setTenantId(tenantId);
                        adj.setInvoiceId(inv.getId());
                        adj.setAdjustmentType(AdjustmentType.LATE_FEE);
                        adj.setAmount(feeAmt);
                        adj.setReason("Automated late fee past grace period (" + fs.getLateFeeGraceDays() + " days).");
                        adj.setCreatedByUserId(actorUserId);
                        adjustmentRepository.save(adj);
                        changed = true;
                    }
                }
            }

            if (changed) {
                invoiceRepository.save(inv);
                updatedCount++;
            }
        }
        return updatedCount;
    }

    // --- Shared Financial State Helper ---

    public static void recomputeInvoiceTotalsAndStatus(FeeInvoice inv, LocalDate today) {
        BigDecimal total = inv.getSubtotalAmount()
                .subtract(inv.getDiscountAmount())
                .add(inv.getLateFeeAmount())
                .max(zero());
        inv.setTotalAmount(total);

        BigDecimal balance = total
                .subtract(inv.getWaivedAmount())
                .subtract(inv.getPaidAmount())
                .add(inv.getRefundedAmount())
                .max(zero());
        inv.setBalanceAmount(balance);

        if (inv.getStatus() == InvoiceStatus.VOID) {
            return;
        }
        if (balance.compareTo(BigDecimal.ZERO) == 0) {
            BigDecimal netPaid = inv.getPaidAmount().subtract(inv.getRefundedAmount());
            if (inv.getWaivedAmount().compareTo(BigDecimal.ZERO) > 0 && netPaid.compareTo(BigDecimal.ZERO) <= 0) {
                inv.setStatus(InvoiceStatus.WAIVED);
            } else if (total.compareTo(BigDecimal.ZERO) == 0) {
                inv.setStatus(InvoiceStatus.WAIVED);
            } else {
                inv.setStatus(InvoiceStatus.PAID);
            }
            return;
        }
        BigDecimal netPaid = inv.getPaidAmount().subtract(inv.getRefundedAmount());
        if (today != null && today.isAfter(inv.getDueDate())) {
            inv.setStatus(InvoiceStatus.OVERDUE);
        } else if (netPaid.compareTo(BigDecimal.ZERO) > 0) {
            inv.setStatus(InvoiceStatus.PARTIALLY_PAID);
        } else {
            inv.setStatus(InvoiceStatus.ISSUED);
        }
    }

    // --- Student Profile & Dashboard Read Ports ---

    @Override
    @Transactional(readOnly = true)
    public StudentDtos.FeeTabSection buildFeeTabForStudent(UUID tenantId, UUID studentId, String currencyCode) {
        List<FeeInvoice> invoices = invoiceRepository
                .findByTenantIdAndStudentIdOrderByIssueDateDescCreatedAtDesc(tenantId, studentId);
        if (invoices.isEmpty()) {
            return new StudentDtos.FeeTabSection(
                    "Sprint 7", currencyCode, zero(), zero(), zero(), List.of()
            );
        }
        BigDecimal totalBilled = zero();
        BigDecimal totalPaidNet = zero();
        BigDecimal totalOutstanding = zero();
        List<StudentDtos.MapItem> items = new ArrayList<>();

        for (FeeInvoice inv : invoices) {
            if (inv.getStatus() != InvoiceStatus.VOID) {
                totalBilled = totalBilled.add(inv.getTotalAmount().subtract(inv.getWaivedAmount()).max(zero()));
                totalPaidNet = totalPaidNet.add(inv.getPaidAmount().subtract(inv.getRefundedAmount()).max(zero()));
                totalOutstanding = totalOutstanding.add(inv.getBalanceAmount());
            }
            if (items.size() < 25) {
                items.add(new StudentDtos.MapItem(
                        inv.getId().toString(),
                        inv.getInvoiceNumber() + " (" + inv.getBillingMonth() + ") — "
                                + inv.getCurrencyCode() + " " + inv.getTotalAmount().toPlainString()
                                + " (Due: " + inv.getBalanceAmount().toPlainString() + ")",
                        inv.getStatus().name(),
                        inv.getDueDate().toString()
                ));
            }
        }
        return new StudentDtos.FeeTabSection(
                "Sprint 7",
                currencyCode,
                totalBilled,
                totalPaidNet,
                totalOutstanding,
                items
        );
    }

    @Transactional(readOnly = true)
    public FeeDtos.FeeDashboardSummary computeDashboardSummary(UUID tenantId) {
        List<FeeInvoice> pending = invoiceRepository.findByTenantIdAndStatusInOrderByDueDateAsc(
                tenantId,
                List.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE)
        );
        BigDecimal overdueTotal = zero();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(
                tenantService.findSummary(tenantId).map(TenantProfileDto::timezone).orElse("Asia/Kolkata")
        )));
        for (FeeInvoice inv : pending) {
            if (inv.getStatus() == InvoiceStatus.OVERDUE || today.isAfter(inv.getDueDate())) {
                overdueTotal = overdueTotal.add(inv.getBalanceAmount());
            }
        }
        return new FeeDtos.FeeDashboardSummary(pending.size(), overdueTotal.setScale(2, RoundingMode.HALF_UP).toPlainString());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> findStudentIdsByFeeStatus(UUID tenantId, String feeStatus) {
        if (tenantId == null || !StringUtils.hasText(feeStatus)) {
            return Set.of();
        }
        String norm = feeStatus.trim().toUpperCase(Locale.ROOT);
        List<FeeInvoice> all = invoiceRepository.findByTenantIdOrderByIssueDateDescCreatedAtDesc(tenantId);
        if ("OVERDUE".equals(norm)) {
            return all.stream()
                    .filter(inv -> inv.getStatus() == InvoiceStatus.OVERDUE)
                    .map(FeeInvoice::getStudentId)
                    .collect(Collectors.toSet());
        }
        if ("UNPAID".equals(norm)) {
            return all.stream()
                    .filter(inv -> inv.getStatus() == InvoiceStatus.ISSUED
                            || inv.getStatus() == InvoiceStatus.PARTIALLY_PAID
                            || inv.getStatus() == InvoiceStatus.OVERDUE)
                    .map(FeeInvoice::getStudentId)
                    .collect(Collectors.toSet());
        }
        if ("PAID".equals(norm)) {
            Set<UUID> withUnpaid = all.stream()
                    .filter(inv -> inv.getStatus() == InvoiceStatus.ISSUED
                            || inv.getStatus() == InvoiceStatus.PARTIALLY_PAID
                            || inv.getStatus() == InvoiceStatus.OVERDUE)
                    .map(FeeInvoice::getStudentId)
                    .collect(Collectors.toSet());
            return all.stream()
                    .filter(inv -> inv.getStatus() == InvoiceStatus.PAID || inv.getStatus() == InvoiceStatus.WAIVED)
                    .map(FeeInvoice::getStudentId)
                    .filter(id -> !withUnpaid.contains(id))
                    .collect(Collectors.toSet());
        }
        return Set.of();
    }

    // --- Private Billing Calculation Helpers ---

    private List<PendingLineItem> computeStudentMonthlyLines(
            YearMonth ym,
            LocalDate monthStart,
            LocalDate monthEnd,
            StudentService.BillingStudentBrief student,
            List<BatchService.BillingEnrollmentBrief> enrollments,
            Map<UUID, List<FeeStructure>> structuresByBatch,
            List<FeeStructure> centreWideStructures,
            List<StudentFeeDiscount> stuDiscounts
    ) {
        int daysInMonth = ym.lengthOfMonth();
        List<PendingLineItem> lines = new ArrayList<>();
        Set<UUID> handledStructureIds = new HashSet<>();

        // 1. Batch-scoped structures for overlapping enrollments
        for (BatchService.BillingEnrollmentBrief enrollment : enrollments) {
            List<FeeStructure> batchStructures = structuresByBatch.get(enrollment.batchId());
            if (batchStructures == null || batchStructures.isEmpty()) {
                continue;
            }
            LocalDate eligStart = maxDate(monthStart, maxDate(enrollment.enrolledFrom(), student.joiningDate()));
            LocalDate eligEnd = enrollment.enrolledTo() != null ? minDate(monthEnd, enrollment.enrolledTo()) : monthEnd;
            if (eligStart.isAfter(eligEnd)) {
                continue;
            }

            List<StudentFeeDiscount> batchDiscounts = stuDiscounts.stream()
                    .filter(d -> enrollment.batchId().equals(d.getBatchId()))
                    .toList();

            addLinesForStructuresInWindow(
                    lines, batchStructures, eligStart, eligEnd, daysInMonth,
                    enrollment.batchId(), enrollment.batchName(), batchDiscounts, handledStructureIds
            );
        }

        // 2. Direct per-student monthly fee (set when registering/editing student) takes precedence over generic centre-wide structures
        boolean hasDirectStudentFee = student.autoGenerateFee()
                && student.monthlyFeeAmount() != null
                && student.monthlyFeeAmount().compareTo(BigDecimal.ZERO) > 0;
        if (hasDirectStudentFee) {
            LocalDate stuStart = maxDate(monthStart, student.joiningDate());
            if (!stuStart.isAfter(monthEnd)) {
                BigDecimal amt = scaleMoney(student.monthlyFeeAmount());
                lines.add(new PendingLineItem(
                        null,
                        null,
                        "Monthly Tuition Fee (" + ym + ")",
                        BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP),
                        amt,
                        amt,
                        zero(),
                        stuStart,
                        monthEnd
                ));
            }
        } else if (!centreWideStructures.isEmpty()) {
            // 3. Centre-wide structures (batchId == null) for active students without a personal monthly fee
            LocalDate stuStart = maxDate(monthStart, student.joiningDate());
            if (!stuStart.isAfter(monthEnd)) {
                addLinesForStructuresInWindow(
                        lines, centreWideStructures, stuStart, monthEnd, daysInMonth,
                        null, "Centre Tuition", List.of(), handledStructureIds
                );
            }
        }
        return lines;
    }

    private void addLinesForStructuresInWindow(
            List<PendingLineItem> out,
            List<FeeStructure> candidates,
            LocalDate windowStart,
            LocalDate windowEnd,
            int daysInMonth,
            UUID batchId,
            String labelPrefix,
            List<StudentFeeDiscount> batchDiscounts,
            Set<UUID> handledStructureIds
    ) {
        // If multiple FULL_MONTH rates share the same fee code in this month, keep the latest effectiveFrom rate
        Map<String, FeeStructure> latestFullMonthByCode = new HashMap<>();
        for (FeeStructure fs : candidates) {
            if (fs.getProrationPolicy() == ProrationPolicy.FULL_MONTH) {
                latestFullMonthByCode.merge(fs.getCode(), fs, (a, b) ->
                        b.getEffectiveFrom().isAfter(a.getEffectiveFrom()) ? b : a);
            }
        }
        for (FeeStructure fs : candidates) {
            if (fs.getProrationPolicy() == ProrationPolicy.FULL_MONTH
                    && latestFullMonthByCode.get(fs.getCode()) != fs) {
                continue;
            }
            LocalDate fsStart = maxDate(windowStart, fs.getEffectiveFrom());
            LocalDate fsEnd = fs.getEffectiveTo() != null ? minDate(windowEnd, fs.getEffectiveTo()) : windowEnd;
            if (fsStart.isAfter(fsEnd)) {
                continue;
            }
            if (handledStructureIds.contains(fs.getId()) && batchId == null) {
                continue;
            }

            long activeDays = ChronoUnit.DAYS.between(fsStart, fsEnd) + 1;
            BigDecimal gross;
            BigDecimal qty;
            if (fs.getProrationPolicy() == ProrationPolicy.PRO_RATA_DAILY && activeDays < daysInMonth) {
                qty = new BigDecimal(activeDays)
                        .divide(new BigDecimal(daysInMonth), 4, RoundingMode.HALF_UP);
                gross = fs.getAmount()
                        .multiply(new BigDecimal(activeDays))
                        .divide(new BigDecimal(daysInMonth), 2, RoundingMode.HALF_UP);
            } else {
                qty = BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP);
                gross = scaleMoney(fs.getAmount());
            }

            BigDecimal batchDisc = computeDiscountAmount(gross, batchDiscounts);
            String desc = labelPrefix + " — " + fs.getName() + " (" + fsStart + " to " + fsEnd + ")";
            out.add(new PendingLineItem(
                    fs.getId(), batchId, desc, qty, scaleMoney(fs.getAmount()), gross, batchDisc, fsStart, fsEnd
            ));
            handledStructureIds.add(fs.getId());
        }
    }

    private static BigDecimal computeDiscountAmount(BigDecimal baseAmount, List<StudentFeeDiscount> discounts) {
        if (baseAmount.compareTo(BigDecimal.ZERO) <= 0 || discounts == null || discounts.isEmpty()) {
            return zero();
        }
        BigDecimal totalDiscount = zero();
        for (StudentFeeDiscount d : discounts) {
            if (d.getDiscountType() == DiscountType.EXEMPTION) {
                return baseAmount;
            }
            if (d.getDiscountType() == DiscountType.PERCENTAGE) {
                totalDiscount = totalDiscount.add(
                        baseAmount.multiply(d.getDiscountValue()).divide(HUNDRED, 2, RoundingMode.HALF_UP)
                );
            } else if (d.getDiscountType() == DiscountType.FLAT) {
                totalDiscount = totalDiscount.add(d.getDiscountValue());
            }
        }
        return totalDiscount.min(baseAmount);
    }

    private static int resolveDueDayForLines(
            StudentService.BillingStudentBrief student,
            List<PendingLineItem> lines,
            List<FeeStructure> structures
    ) {
        if (student != null && student.feeDueDay() != null) {
            return clampDueDay(student.feeDueDay());
        }
        Map<UUID, FeeStructure> byId = structures.stream().collect(Collectors.toMap(FeeStructure::getId, f -> f));
        int dueDay = 10;
        for (PendingLineItem pli : lines) {
            FeeStructure fs = pli.feeStructureId() != null ? byId.get(pli.feeStructureId()) : null;
            if (fs != null) {
                dueDay = fs.getDueDayOfMonth();
                break;
            }
        }
        return clampDueDay(dueDay);
    }

    private static LocalDate adjustDueDateForHolidays(
            LocalDate originalDueDate,
            Set<UUID> batchIds,
            List<Holiday> holidays
    ) {
        if (holidays == null || holidays.isEmpty()) {
            return originalDueDate;
        }
        LocalDate candidate = originalDueDate;
        for (int i = 0; i < 14; i++) {
            LocalDate current = candidate;
            boolean isHoliday = holidays.stream().anyMatch(h ->
                    current.equals(h.getHolidayDate())
                            && (h.getBatchId() == null || batchIds.contains(h.getBatchId()))
            );
            if (!isHoliday) {
                return candidate;
            }
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    private static Optional<FeeStructure> findLateFeeStructure(List<InvoiceItem> items, List<FeeStructure> structures) {
        Set<UUID> ids = items.stream()
                .map(InvoiceItem::getFeeStructureId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        return structures.stream()
                .filter(fs -> ids.contains(fs.getId()) && fs.getLateFeeAmount().compareTo(BigDecimal.ZERO) > 0)
                .findFirst();
    }

    public List<FeeDtos.InvoiceDto> hydrateInvoices(UUID tenantId, List<FeeInvoice> invoices) {
        if (invoices.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = invoices.stream().map(FeeInvoice::getStudentId).collect(Collectors.toSet());
        Set<UUID> invoiceIds = invoices.stream().map(FeeInvoice::getId).collect(Collectors.toSet());

        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        Map<UUID, List<FeeDtos.InvoiceItemDto>> itemsByInv = itemRepository
                .findByTenantIdAndInvoiceIdInOrderByCreatedAtAsc(tenantId, invoiceIds)
                .stream()
                .collect(Collectors.groupingBy(
                        InvoiceItem::getInvoiceId,
                        Collectors.mapping(FeeDtos.InvoiceItemDto::from, Collectors.toList())
                ));
        Map<UUID, List<FeeDtos.AdjustmentDto>> adjByInv = adjustmentRepository
                .findByTenantIdAndInvoiceIdInOrderByCreatedAtDesc(tenantId, invoiceIds)
                .stream()
                .collect(Collectors.groupingBy(
                        PaymentAdjustment::getInvoiceId,
                        Collectors.mapping(FeeDtos.AdjustmentDto::from, Collectors.toList())
                ));

        return invoices.stream()
                .map(inv -> {
                    StudentDtos.StudentBrief sb = students.get(inv.getStudentId());
                    return FeeDtos.InvoiceDto.from(
                            inv,
                            sb != null ? sb.fullName() : "Student",
                            sb != null ? sb.admissionNumber() : "",
                            itemsByInv.getOrDefault(inv.getId(), List.of()),
                            adjByInv.getOrDefault(inv.getId(), List.of())
                    );
                })
                .toList();
    }

    private List<FeeDtos.StudentFeeDiscountDto> hydrateDiscounts(UUID tenantId, List<StudentFeeDiscount> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = rows.stream().map(StudentFeeDiscount::getStudentId).collect(Collectors.toSet());
        Set<UUID> batchIds = rows.stream()
                .map(StudentFeeDiscount::getBatchId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> students = studentService.findStudentBriefsForTenant(tenantId, studentIds);
        Map<UUID, String> batches = batchService.findBatchNamesByIds(tenantId, batchIds);

        return rows.stream()
                .map(d -> {
                    StudentDtos.StudentBrief sb = students.get(d.getStudentId());
                    return FeeDtos.StudentFeeDiscountDto.from(
                            d,
                            sb != null ? sb.fullName() : "Student",
                            d.getBatchId() != null ? batches.getOrDefault(d.getBatchId(), "Batch") : null
                    );
                })
                .toList();
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static YearMonth parseBillingMonth(String raw) {
        try {
            return YearMonth.parse(raw.trim());
        } catch (Exception ex) {
            throw validationError("billingMonth", "billingMonth must use YYYY-MM format.");
        }
    }

    private static int clampDueDay(int day) {
        return Math.min(Math.max(day, 1), 28);
    }

    private static LocalDate maxDate(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDate minDate(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    public static BigDecimal scaleMoney(BigDecimal raw) {
        if (raw == null) {
            return zero();
        }
        return raw.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    private record PendingLineItem(
            UUID feeStructureId,
            UUID batchId,
            String description,
            BigDecimal quantity,
            BigDecimal unitAmount,
            BigDecimal grossAmount,
            BigDecimal discountAmount,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {
    }

    public record CreateFeeStructureCommand(
            UUID batchId,
            String code,
            String name,
            BillingFrequency billingFrequency,
            BigDecimal amount,
            Integer dueDayOfMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            ProrationPolicy prorationPolicy,
            BigDecimal lateFeeAmount,
            Integer lateFeeGraceDays,
            Boolean active
    ) {
    }

    public record UpdateFeeStructureCommand(
            String name,
            BigDecimal amount,
            Integer dueDayOfMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            ProrationPolicy prorationPolicy,
            BigDecimal lateFeeAmount,
            Integer lateFeeGraceDays,
            Boolean active
    ) {
    }

    @Override
    @Transactional(readOnly = true)
    public String summarizeStudentFees(UUID tenantId, UUID studentId, String preferredLanguage) {
        List<FeeInvoice> invoices = invoiceRepository
                .findByTenantIdAndStudentIdOrderByIssueDateDescCreatedAtDesc(tenantId, studentId);
        if (invoices.isEmpty()) {
            return "ta".equalsIgnoreCase(preferredLanguage)
                    ? "நிலுவை கட்டண ரசீதுகள் எதுவும் இல்லை."
                    : "No fee invoices found.";
        }
        BigDecimal totalPending = invoices.stream()
                .filter(i -> i.getStatus() != InvoiceStatus.VOID && i.getStatus() != InvoiceStatus.WAIVED)
                .map(FeeInvoice::getBalanceAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        FeeInvoice latest = invoices.getFirst();
        if ("ta".equalsIgnoreCase(preferredLanguage)) {
            return "மொத்த நிலுவை: " + latest.getCurrencyCode() + " " + totalPending
                    + ". சமீபத்திய பில் (" + latest.getBillingMonth() + "): நிலை " + latest.getStatus()
                    + ", கடைசி தேதி " + latest.getDueDate() + ".";
        }
        return "Total Pending Balance: " + latest.getCurrencyCode() + " " + totalPending
                + ". Latest (" + latest.getBillingMonth() + "): Status " + latest.getStatus()
                + ", Due " + latest.getDueDate() + ".";
    }

    public record CreateDiscountCommand(
            UUID studentId,
            UUID batchId,
            DiscountType discountType,
            BigDecimal discountValue,
            String reason,
            LocalDate effectiveFrom,
            LocalDate effectiveTo
    ) {
    }

    public record CustomInvoiceItemInput(
            UUID batchId,
            String description,
            BigDecimal quantity,
            BigDecimal unitAmount
    ) {
    }

    public record CreateCustomInvoiceCommand(
            UUID studentId,
            LocalDate issueDate,
            LocalDate dueDate,
            BigDecimal discountAmount,
            String notes,
            List<CustomInvoiceItemInput> items
    ) {
    }
}
