
package com.garmentqc.system.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.garmentqc.system.dto.DailyProductivityResponse;
import com.garmentqc.system.dto.HourlyProductivityResponse;
import com.garmentqc.system.dto.ProductivitySummaryResponse;
import com.garmentqc.system.dto.SectionProductivityPeriodSummaryResponse;
import com.garmentqc.system.dto.SectionProductivitySummaryResponse;
import com.garmentqc.system.enums.Role;
import com.garmentqc.system.enums.Section;
import com.garmentqc.system.exception.BadRequestException;
import com.garmentqc.system.exception.ResourceNotFoundException;
import com.garmentqc.system.model.Attendance;
import com.garmentqc.system.model.Inspection;
import com.garmentqc.system.model.SectionProductivityTarget;
import com.garmentqc.system.model.User;
import com.garmentqc.system.repository.AttendanceRepository;
import com.garmentqc.system.repository.InspectionRepository;
import com.garmentqc.system.repository.SectionProductivityTargetRepository;
import com.garmentqc.system.repository.UserRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductivityService {

        private static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");

        private static final DateTimeFormatter HOUR_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

        private final UserRepository userRepository;
        private final AttendanceRepository attendanceRepository;
        private final InspectionRepository inspectionRepository;
        private final SectionProductivityTargetRepository targetRepository;

        public DailyProductivityResponse getDailyProductivity(
                        String username,
                        LocalDate date) {

                User user = getUser(username);

                if (user.getSection() == null) {
                        throw new BadRequestException(
                                        "User belum memiliki section.");
                }

                Attendance attendance = attendanceRepository
                                .findByUser_IdAndAttendanceDate(user.getId(), date)
                                .orElseThrow(() -> new BadRequestException(
                                                "Attendance tidak ditemukan untuk tanggal tersebut."));

                int targetPerHour = getTargetPerHour(user);

                return calculateDailyProductivity(
                                user,
                                attendance,
                                targetPerHour);
        }

        public ProductivitySummaryResponse getLiveProductivitySummary(
                        String username) {

                return getLiveProductivityResult(username).summary();
        }

        public List<HourlyProductivityResponse> getLiveHourlyProductivity(
                        String username) {

                return getLiveProductivityResult(username).hourly();
        }

        public DailyProductivityResponse getLiveProductivity(
                        String username) {

                LiveProductivityResult result = getLiveProductivityResult(username);

                return new DailyProductivityResponse(
                                result.summary(),
                                result.hourly());
        }

        public DailyProductivityResponse getDailyProductivityForAdmin(
                        String viewerUsername,
                        String targetUserId,
                        LocalDate date) {

                User targetUser = validateProductivityAccess(
                                viewerUsername,
                                targetUserId);

                return getDailyProductivity(targetUser.getUsername(), date);
        }

        public ProductivitySummaryResponse getLiveProductivitySummaryForAdmin(
                        String viewerUsername,
                        String targetUserId) {

                User targetUser = validateProductivityAccess(
                                viewerUsername,
                                targetUserId);

                return getLiveProductivitySummary(targetUser.getUsername());
        }

        public List<HourlyProductivityResponse> getLiveHourlyProductivityForAdmin(
                        String viewerUsername,
                        String targetUserId) {

                User targetUser = validateProductivityAccess(
                                viewerUsername,
                                targetUserId);

                return getLiveHourlyProductivity(targetUser.getUsername());
        }

        public List<ProductivitySummaryResponse> getSectionDailyProductivity(
                        String viewerUsername,
                        String sectionName,
                        LocalDate date) {

                Section section = validateProductivitySection(sectionName);
                validateSectionAccess(viewerUsername, section);

                if (date == null) {
                        throw new BadRequestException("Tanggal wajib diisi.");
                }

                List<User> users = getSectionQcUsers(section);

                if (users.isEmpty()) {
                        return List.of();
                }

                Map<String, Attendance> attendanceMap = getAttendanceMap(users, date);

                Map<String, List<Inspection>> inspectionMap = getInspectionMap(users, date);

                int targetPerHour = getSectionTargetPerHour(section);

                List<ProductivitySummaryResponse> result = new ArrayList<>();

                for (User user : users) {

                        Attendance attendance = attendanceMap.get(user.getId());

                        if (!hasCompletedAttendance(attendance)) {
                                continue;
                        }

                        List<Inspection> inspections = inspectionMap.getOrDefault(
                                        user.getId(),
                                        List.of());

                        result.add(calculateDailySummary(
                                        user,
                                        attendance,
                                        inspections,
                                        date,
                                        targetPerHour));
                }

                return result;
        }

        public List<DailyProductivityResponse> getDailyProductivityRange(
                        String username,
                        LocalDate startDate,
                        LocalDate endDate) {

                validateDateRange(startDate, endDate);

                User user = getUser(username);

                if (user.getSection() == null) {
                        throw new BadRequestException("User belum memiliki section.");
                }

                List<DailyProductivityResponse> result = new ArrayList<>();

                for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {

                        Attendance attendance = attendanceRepository
                                        .findByUser_IdAndAttendanceDate(user.getId(), date)
                                        .orElse(null);

                        if (!hasCompletedAttendance(attendance)) {
                                continue;
                        }

                        result.add(getDailyProductivity(username, date));
                }

                return result;
        }

        public List<ProductivitySummaryResponse> getSectionLiveProductivity(
                        String viewerUsername,
                        String sectionName) {

                Section section = validateProductivitySection(sectionName);
                validateSectionAccess(viewerUsername, section);

                LocalDate today = LocalDate.now(ZONE);
                Instant now = Instant.now();

                List<User> users = getSectionQcUsers(section);

                if (users.isEmpty()) {
                        return List.of();
                }

                Map<String, Attendance> attendanceMap = getAttendanceMap(users, today);

                Map<String, List<Inspection>> inspectionMap = getInspectionMap(users, today);

                int targetPerHour = getSectionTargetPerHour(section);

                List<ProductivitySummaryResponse> result = new ArrayList<>();

                for (User user : users) {

                        Attendance attendance = attendanceMap.get(user.getId());

                        if (!hasActiveAttendance(attendance, now)) {
                                continue;
                        }

                        List<Inspection> inspections = inspectionMap.getOrDefault(
                                        user.getId(),
                                        List.of());

                        result.add(calculateLiveSummary(
                                        user,
                                        attendance,
                                        inspections,
                                        targetPerHour,
                                        today,
                                        now));
                }

                return result;
        }

        public SectionProductivitySummaryResponse getAllSectionLiveSummary(
                        String viewerUsername) {

                User viewer = getUser(viewerUsername);

                if (viewer.getRole() != Role.SUPER_ADMIN) {
                        throw new AccessDeniedException(
                                        "Hanya SUPER_ADMIN yang dapat melihat produktivitas seluruh section.");
                }

                LocalDate today = LocalDate.now(ZONE);
                Instant now = Instant.now();

                List<Section> sections = List.of(
                                Section.SEWING,
                                Section.WASHING,
                                Section.FINISHING,
                                Section.PACKING);

                List<User> users = userRepository.findBySectionIn(sections)
                                .stream()
                                .filter(user -> user.getRole() == Role.USER)
                                .toList();

                if (users.isEmpty()) {
                        return new SectionProductivitySummaryResponse(
                                        "ALL", today.toString(),
                                        0, 0, 0, 0, 0, 0, 0);
                }

                List<String> userIds = users.stream()
                                .map(User::getId)
                                .toList();

                Map<String, Attendance> attendanceMap = getAttendanceMap(
                                users, today);

                Map<String, List<Inspection>> inspectionMap = getInspectionMap(
                                users, today);

                Map<Section, Integer> targetMap = targetRepository.findBySectionInAndActiveTrue(sections)
                                .stream()
                                .collect(Collectors.toMap(
                                                SectionProductivityTarget::getSection,
                                                SectionProductivityTarget::getTargetPerHour));

                Map<Section, Integer> inspectedBySection = new HashMap<>();
                Map<Section, Double> targetBySection = new HashMap<>();

                int activeOperators = 0;
                int completedOperators = 0;

                for (User user : users) {

                        Section section = user.getSection();

                        Attendance attendance = attendanceMap.get(user.getId());

                        if (attendance == null
                                        || attendance.getCheckInAt() == null
                                        || !attendance.getCheckInAt().isBefore(now)) {
                                continue;
                        }

                        List<Inspection> inspections = inspectionMap.getOrDefault(
                                        user.getId(), List.of());

                        Integer targetPerHour = targetMap.get(section);

                        if (targetPerHour == null) {
                                throw new ResourceNotFoundException(
                                                "Target produktivitas section " + section
                                                                + " belum dikonfigurasi.");
                        }

                        ProductivitySummaryResponse summary;

                        if (attendance.getCheckOutAt() != null) {

                                if (!hasCompletedAttendance(attendance)) {
                                        continue;
                                }

                                summary = calculateDailySummary(
                                                user,
                                                attendance,
                                                inspections,
                                                today,
                                                targetPerHour);

                                completedOperators++;

                        } else {

                                summary = calculateLiveSummary(
                                                user,
                                                attendance,
                                                inspections,
                                                targetPerHour,
                                                today,
                                                now);

                                activeOperators++;
                        }

                        if (section != Section.PACKING) {
                                inspectedBySection.merge(
                                                section,
                                                valueOrZero(summary.inspectedQuantity()),
                                                Integer::sum);
                        }

                        targetBySection.merge(
                                        section,
                                        valueOrZero(summary.targetQuantity()),
                                        Double::sum);
                }

                long totalInspected = inspectedBySection.values()
                                .stream()
                                .mapToLong(Integer::longValue)
                                .sum();

                long totalTarget = 0;

                for (Section section : sections) {
                        totalTarget += Math.round(
                                        targetBySection.getOrDefault(section, 0.0));
                }

                int totalOperators = activeOperators + completedOperators;

                double productivityRate = calculateRate(
                                totalInspected,
                                totalTarget);

                long remainingQuantity = Math.max(
                                0,
                                totalTarget - totalInspected);

                return new SectionProductivitySummaryResponse(
                                "ALL",
                                today.toString(),
                                totalOperators,
                                activeOperators,
                                completedOperators,
                                (int) totalInspected,
                                (int) totalTarget,
                                round(productivityRate),
                                (int) remainingQuantity);
        }

        public SectionProductivityPeriodSummaryResponse getAllSectionPeriodSummary(
                        String viewerUsername,
                        LocalDate startDate,
                        LocalDate endDate) {

                User viewer = getUser(viewerUsername);

                if (viewer.getRole() != Role.SUPER_ADMIN) {
                        throw new AccessDeniedException(
                                        "Hanya SUPER_ADMIN yang dapat melihat produktivitas seluruh section.");
                }

                validateDateRange(startDate, endDate);

                List<Section> sections = List.of(
                                Section.SEWING,
                                Section.WASHING,
                                Section.FINISHING,
                                Section.PACKING);

                List<User> users = userRepository.findBySectionIn(sections)
                                .stream()
                                .filter(user -> user.getRole() == Role.USER)
                                .toList();

                int totalOperators = users.size();

                if (users.isEmpty()) {
                        return new SectionProductivityPeriodSummaryResponse(
                                        "ALL",
                                        startDate,
                                        endDate,
                                        0, 0, 0, 0, 0, 0);
                }

                List<String> userIds = users.stream()
                                .map(User::getId)
                                .toList();

                List<Attendance> attendances = attendanceRepository.findByUser_IdInAndAttendanceDateBetween(
                                userIds,
                                startDate,
                                endDate);

                Map<UserDateKey, Attendance> attendanceMap = new HashMap<>();

                for (Attendance attendance : attendances) {

                        UserDateKey key = new UserDateKey(
                                        attendance.getUser().getId(),
                                        attendance.getAttendanceDate());

                        attendanceMap.put(key, attendance);
                }

                Instant rangeStart = startDate
                                .atStartOfDay(ZONE)
                                .toInstant();

                Instant rangeEnd = endDate
                                .plusDays(1)
                                .atStartOfDay(ZONE)
                                .toInstant();

                List<Inspection> inspections = inspectionRepository.findBySubmittedBy_IdInAndCreatedAtBetween(
                                userIds,
                                rangeStart,
                                rangeEnd);

                Map<UserDateKey, List<Inspection>> inspectionMap = new HashMap<>();

                for (Inspection inspection : inspections) {

                        if (inspection.getCreatedAt() == null
                                        || inspection.getSubmittedBy() == null) {
                                continue;
                        }

                        LocalDate inspectionDate = inspection.getCreatedAt()
                                        .atZone(ZONE)
                                        .toLocalDate();

                        UserDateKey key = new UserDateKey(
                                        inspection.getSubmittedBy().getId(),
                                        inspectionDate);

                        inspectionMap.computeIfAbsent(
                                        key,
                                        k -> new ArrayList<>()).add(inspection);
                }

                Map<Section, Integer> targetMap = targetRepository.findBySectionInAndActiveTrue(sections)
                                .stream()
                                .collect(Collectors.toMap(
                                                SectionProductivityTarget::getSection,
                                                SectionProductivityTarget::getTargetPerHour));

                long totalInspected = 0;
                long totalTarget = 0;
                int completedOperatorDays = 0;

                for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {

                        Map<Section, Long> dailyInspected = new HashMap<>();
                        Map<Section, Double> dailyTarget = new HashMap<>();

                        Map<Section, Integer> dailyCompleted = new HashMap<>();

                        for (User user : users) {

                                Section section = user.getSection();

                                UserDateKey key = new UserDateKey(
                                                user.getId(),
                                                date);

                                Attendance attendance = attendanceMap.get(key);

                                if (!hasCompletedAttendance(attendance)) {
                                        continue;
                                }

                                Integer targetPerHour = targetMap.get(section);

                                if (targetPerHour == null) {
                                        throw new ResourceNotFoundException(
                                                        "Target produktivitas section "
                                                                        + section
                                                                        + " belum dikonfigurasi.");
                                }

                                List<Inspection> userInspections = inspectionMap.getOrDefault(
                                                key,
                                                List.of());

                                ProductivitySummaryResponse summary = calculateDailySummary(
                                                user,
                                                attendance,
                                                userInspections,
                                                date,
                                                targetPerHour);

                                dailyInspected.merge(
                                                section,
                                                (long) valueOrZero(summary.inspectedQuantity()),
                                                Long::sum);

                                dailyTarget.merge(
                                                section,
                                                valueOrZero(summary.targetQuantity()),
                                                Double::sum);

                                dailyCompleted.merge(
                                                section,
                                                1,
                                                Integer::sum);
                        }

                        for (Section section : sections) {

                                long inspected = dailyInspected.getOrDefault(section, 0L);

                                double target = dailyTarget.getOrDefault(section, 0.0);

                                if (section != Section.PACKING) {
                                        totalInspected += inspected;
                                }

                                totalTarget += Math.round(target);

                                completedOperatorDays += dailyCompleted.getOrDefault(
                                                section,
                                                0);
                        }
                }

                double productivityRate = calculateRate(
                                totalInspected,
                                totalTarget);

                long remainingQuantity = Math.max(
                                0,
                                totalTarget - totalInspected);

                return new SectionProductivityPeriodSummaryResponse(
                                "ALL",
                                startDate,
                                endDate,
                                totalOperators,
                                completedOperatorDays,
                                totalInspected,
                                totalTarget,
                                round(productivityRate),
                                remainingQuantity);
        }

        public Page<ProductivitySummaryResponse> getSectionLiveProductivityPaginated(
                        String viewerUsername,
                        String sectionName,
                        Pageable pageable) {

                List<ProductivitySummaryResponse> result = getSectionLiveProductivity(
                                viewerUsername,
                                sectionName);

                List<ProductivitySummaryResponse> sortedResult = new ArrayList<>(result);

                Comparator<ProductivitySummaryResponse> comparator = switch (pageable.getSort().stream()
                                .findFirst()
                                .map(Sort.Order::getProperty)
                                .orElse("username")) {

                        case "nama" -> Comparator.comparing(
                                        ProductivitySummaryResponse::nama,
                                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));

                        case "productivityRate" -> Comparator.comparing(
                                        ProductivitySummaryResponse::productivityRate,
                                        Comparator.nullsLast(Double::compareTo));

                        case "inspectedQuantity" -> Comparator.comparing(
                                        ProductivitySummaryResponse::inspectedQuantity,
                                        Comparator.nullsLast(Integer::compareTo));

                        default -> Comparator.comparing(
                                        ProductivitySummaryResponse::username,
                                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
                };

                Sort.Direction direction = pageable.getSort().stream()
                                .findFirst()
                                .map(Sort.Order::getDirection)
                                .orElse(Sort.Direction.ASC);

                if (direction == Sort.Direction.DESC) {
                        comparator = comparator.reversed();
                }

                sortedResult.sort(comparator);

                int start = (int) pageable.getOffset();

                if (start >= sortedResult.size()) {
                        return new PageImpl<>(
                                        List.of(),
                                        pageable,
                                        sortedResult.size());
                }

                int end = Math.min(start + pageable.getPageSize(), sortedResult.size());

                return new PageImpl<>(
                                sortedResult.subList(start, end),
                                pageable,
                                sortedResult.size());
        }

        public SectionProductivitySummaryResponse getSectionDailySummary(
                        String viewerUsername,
                        String sectionName,
                        LocalDate date) {

                Section section = validateProductivitySection(sectionName);
                validateSectionAccess(viewerUsername, section);

                if (date == null) {
                        throw new BadRequestException("Tanggal wajib diisi.");
                }

                List<ProductivitySummaryResponse> summaries = getSectionDailyProductivity(
                                viewerUsername,
                                sectionName,
                                date);

                int completedOperators = summaries.size();

                int totalInspected = summaries.stream()
                                .mapToInt(s -> valueOrZero(s.inspectedQuantity()))
                                .sum();

                double totalTarget = summaries.stream()
                                .mapToDouble(s -> valueOrZero(s.targetQuantity()))
                                .sum();

                double rate = calculateRate(totalInspected, totalTarget);

                int roundedTarget = (int) Math.round(totalTarget);
                int remaining = Math.max(0, roundedTarget - totalInspected);

                return new SectionProductivitySummaryResponse(
                                section.name(),
                                date.toString(),
                                completedOperators,
                                0,
                                completedOperators,
                                totalInspected,
                                roundedTarget,
                                round(rate),
                                remaining);
        }

        public SectionProductivitySummaryResponse getSectionLiveSummary(
                        String viewerUsername,
                        String sectionName) {

                Section section = validateProductivitySection(sectionName);
                validateSectionAccess(viewerUsername, section);

                LocalDate today = LocalDate.now(ZONE);
                Instant now = Instant.now();

                List<User> users = getSectionQcUsers(section);

                if (users.isEmpty()) {
                        return new SectionProductivitySummaryResponse(
                                        section.name(),
                                        today.toString(),
                                        0, 0, 0, 0, 0, 0, 0);
                }

                Map<String, Attendance> attendanceMap = getAttendanceMap(users, today);

                Map<String, List<Inspection>> inspectionMap = getInspectionMap(users, today);

                int targetPerHour = getSectionTargetPerHour(section);

                int activeOperators = 0;
                int completedOperators = 0;
                int totalInspected = 0;
                double totalTarget = 0;

                for (User user : users) {

                        Attendance attendance = attendanceMap.get(user.getId());

                        if (attendance == null
                                        || attendance.getCheckInAt() == null
                                        || !attendance.getCheckInAt().isBefore(now)) {
                                continue;
                        }

                        List<Inspection> inspections = inspectionMap.getOrDefault(
                                        user.getId(),
                                        List.of());

                        ProductivitySummaryResponse summary;

                        if (attendance.getCheckOutAt() != null) {

                                if (!hasCompletedAttendance(attendance)) {
                                        continue;
                                }

                                summary = calculateDailySummary(
                                                user,
                                                attendance,
                                                inspections,
                                                today,
                                                targetPerHour);

                                completedOperators++;

                        } else {

                                summary = calculateLiveSummary(
                                                user,
                                                attendance,
                                                inspections,
                                                targetPerHour,
                                                today,
                                                now);

                                activeOperators++;
                        }

                        totalInspected += valueOrZero(summary.inspectedQuantity());
                        totalTarget += valueOrZero(summary.targetQuantity());
                }

                int totalOperators = activeOperators + completedOperators;

                double rate = calculateRate(totalInspected, totalTarget);

                int remaining = Math.max(
                                0,
                                (int) Math.round(totalTarget) - totalInspected);

                return new SectionProductivitySummaryResponse(
                                section.name(),
                                today.toString(),
                                totalOperators,
                                activeOperators,
                                completedOperators,
                                totalInspected,
                                (int) Math.round(totalTarget),
                                round(rate),
                                remaining);
        }

        public Page<DailyProductivityResponse> getDailyProductivityRangePaginated(
                        String username,
                        LocalDate startDate,
                        LocalDate endDate,
                        Pageable pageable) {

                validateDateRange(startDate, endDate);

                User user = getUser(username);

                if (user.getSection() == null) {
                        throw new BadRequestException(
                                        "User belum memiliki section.");
                }

                Page<Attendance> attendancePage = attendanceRepository
                                .findByUser_IdAndAttendanceDateBetweenAndCheckOutAtIsNotNull(
                                                user.getId(),
                                                startDate,
                                                endDate,
                                                pageable);

                int targetPerHour = getTargetPerHour(user);

                return attendancePage.map(attendance -> calculateDailyProductivity(
                                user,
                                attendance,
                                targetPerHour));
        }

        public Page<ProductivitySummaryResponse> getSectionDailyProductivityPaginated(
                        String viewerUsername,
                        String sectionName,
                        LocalDate startDate,
                        LocalDate endDate,
                        Pageable pageable) {

                Section section = validateProductivitySection(sectionName);
                validateSectionAccess(viewerUsername, section);

                if (startDate == null || endDate == null) {
                        throw new BadRequestException("Tanggal awal dan tanggal akhir wajib diisi.");
                }

                if (startDate.isAfter(endDate)) {
                        throw new BadRequestException("Tanggal awal tidak boleh setelah tanggal akhir.");
                }

                Page<Attendance> attendancePage = attendanceRepository.findQcAttendancesByDateRange(
                                Role.USER,
                                section,
                                startDate,
                                endDate,
                                pageable);

                List<Attendance> attendances = attendancePage.getContent();

                if (attendances.isEmpty()) {
                        return new PageImpl<>(
                                        List.of(),
                                        pageable,
                                        attendancePage.getTotalElements());
                }

                List<String> userIds = attendances.stream()
                                .map(attendance -> attendance.getUser().getId())
                                .distinct()
                                .toList();

                Instant rangeStart = startDate.atStartOfDay(ZONE).toInstant();
                Instant rangeEnd = endDate.plusDays(1).atStartOfDay(ZONE).toInstant();

                List<Inspection> allInspections = inspectionRepository
                                .findBySubmittedBy_IdInAndCreatedAtBetween(
                                                userIds,
                                                rangeStart,
                                                rangeEnd);

                Map<String, List<Inspection>> inspectionMap = allInspections.stream()
                                .collect(Collectors.groupingBy(
                                                inspection -> inspection.getSubmittedBy().getId()
                                                                + "_" + inspection.getCreatedAt()
                                                                                .atZone(ZONE)
                                                                                .toLocalDate()));

                int targetPerHour = getSectionTargetPerHour(section);

                List<ProductivitySummaryResponse> result = new ArrayList<>();

                for (Attendance attendance : attendances) {

                        User user = attendance.getUser();
                        LocalDate date = attendance.getAttendanceDate();

                        List<Inspection> inspections = inspectionMap.getOrDefault(
                                        user.getId() + "_" + date,
                                        List.of());

                        result.add(calculateDailySummary(
                                        user,
                                        attendance,
                                        inspections,
                                        date,
                                        targetPerHour));
                }

                return new PageImpl<>(
                                result,
                                pageable,
                                attendancePage.getTotalElements());
        }

        private Section validateProductivitySection(String sectionName) {

                if (sectionName == null || sectionName.isBlank()) {
                        throw new BadRequestException("Section wajib diisi.");
                }

                Section section;

                try {
                        section = Section.valueOf(
                                        sectionName.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                        throw new BadRequestException("Section tidak valid.");
                }

                if (section != Section.SEWING
                                && section != Section.FINISHING
                                && section != Section.WASHING
                                && section != Section.PACKING) {

                        throw new BadRequestException(
                                        "Produktivitas hanya tersedia untuk section "
                                                        + "SEWING, FINISHING, WASHING, dan PACKING.");
                }

                return section;
        }

        private void validateSectionAccess(
                        String username,
                        Section requestedSection) {

                User currentUser = getUser(username);

                if (currentUser.getRole() == Role.SUPER_ADMIN) {
                        return;
                }

                if (currentUser.getRole() == Role.ADMIN) {

                        if (currentUser.getSection() != requestedSection) {
                                throw new AccessDeniedException(
                                                "Kamu hanya dapat melihat produktivitas section sendiri.");
                        }

                        return;
                }

                throw new AccessDeniedException("Kamu tidak memiliki akses.");
        }

        private User validateProductivityAccess(
                        String viewerUsername,
                        String targetUserId) {

                User viewer = getUser(viewerUsername);

                if (viewer.getRole() != Role.ADMIN
                                && viewer.getRole() != Role.SUPER_ADMIN) {

                        throw new AccessDeniedException(
                                        "Anda tidak memiliki akses melihat produktivitas user lain.");
                }

                User targetUser = userRepository.findById(targetUserId)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "User QC tidak ditemukan."));

                if (targetUser.getRole() != Role.USER) {
                        throw new BadRequestException(
                                        "Produktivitas hanya tersedia untuk user QC.");
                }

                if (targetUser.getSection() == null) {
                        throw new BadRequestException(
                                        "User QC belum memiliki section.");
                }

                if (viewer.getRole() == Role.SUPER_ADMIN) {
                        return targetUser;
                }

                if (viewer.getSection() == null
                                || viewer.getSection() != targetUser.getSection()) {

                        throw new AccessDeniedException(
                                        "Anda hanya dapat melihat produktivitas QC dari section Anda.");
                }

                return targetUser;
        }

        private LiveProductivityResult getLiveProductivityResult(
                        String username) {

                User user = getUser(username);

                if (user.getSection() == null) {
                        throw new BadRequestException("User belum memiliki section.");
                }

                LocalDate today = LocalDate.now(ZONE);
                Instant now = Instant.now();

                Attendance attendance = attendanceRepository
                                .findByUser_IdAndAttendanceDate(user.getId(), today)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Data absensi hari ini tidak ditemukan."));

                validateAttendance(attendance);

                if (attendance.getCheckOutAt() != null) {
                        throw new BadRequestException(
                                        "Karyawan sudah check-out. Silakan gunakan produktivitas harian.");
                }

                if (!now.isAfter(attendance.getCheckInAt())) {
                        throw new BadRequestException(
                                        "Waktu check-in belum dimulai.");
                }

                int targetPerHour = getTargetPerHour(user);

                List<Inspection> inspections = getDailyInspections(user, today);

                if (isPacking(user)) {

                        long elapsedMinutes = ChronoUnit.MINUTES.between(
                                        attendance.getCheckInAt(),
                                        now);

                        int breakMinutes = calculateBreakMinutes(elapsedMinutes);

                        int effectiveMinutes = (int) Math.max(
                                        0,
                                        elapsedMinutes - breakMinutes);

                        int effectiveHours = effectiveMinutes / 60;

                        double target = (double) targetPerHour * effectiveHours;

                        int totalInspected = calculateDailyInspected(
                                        attendance,
                                        inspections,
                                        now);

                        ProductivitySummaryResponse summary = createProductivitySummary(
                                        user,
                                        today,
                                        totalInspected,
                                        effectiveMinutes,
                                        target);

                        return new LiveProductivityResult(
                                        summary,
                                        createPackingDailyResponse(totalInspected, target));
                }

                Instant completedUntil = now
                                .atZone(ZONE)
                                .truncatedTo(ChronoUnit.HOURS)
                                .toInstant();

                LiveCalculation calculation = calculateLiveHourlyProductivity(
                                attendance,
                                inspections,
                                targetPerHour,
                                completedUntil,
                                now);

                ProductivitySummaryResponse summary = createProductivitySummary(
                                user,
                                today,
                                calculation.totalInspected(),
                                calculation.effectiveMinutes(),
                                calculation.totalTarget());

                return new LiveProductivityResult(
                                summary,
                                calculation.hourly());
        }

        private LiveCalculation calculateLiveHourlyProductivity(
                        Attendance attendance,
                        List<Inspection> inspections,
                        int targetPerHour,
                        Instant completedUntil,
                        Instant now) {

                Map<Instant, Integer> inspectedByHour = groupInspectionsByHour(
                                attendance,
                                inspections,
                                now);

                List<HourlyProductivityResponse> result = new ArrayList<>();

                Instant checkIn = attendance.getCheckInAt();

                long elapsedMinutes = ChronoUnit.MINUTES.between(checkIn, now);

                int estimatedBreakMinutes = calculateBreakMinutes(elapsedMinutes);

                int effectiveMinutes = (int) Math.max(
                                0,
                                elapsedMinutes - estimatedBreakMinutes);

                int remainingTargetHours = effectiveMinutes / 60;

                Instant currentHour = checkIn
                                .atZone(ZONE)
                                .truncatedTo(ChronoUnit.HOURS)
                                .toInstant();

                int totalInspected = 0;
                double totalTarget = 0;

                while (!currentHour.plus(1, ChronoUnit.HOURS)
                                .isAfter(completedUntil)) {

                        Instant nextHour = currentHour.plus(1, ChronoUnit.HOURS);

                        Instant effectiveStart = currentHour.isAfter(checkIn)
                                        ? currentHour
                                        : checkIn;

                        long workingMinutes = ChronoUnit.MINUTES.between(
                                        effectiveStart,
                                        nextHour);

                        int inspected = inspectedByHour.getOrDefault(
                                        currentHour,
                                        0);

                        double hourlyTarget = 0;

                        if (workingMinutes == 60 && remainingTargetHours > 0) {
                                hourlyTarget = targetPerHour;
                                remainingTargetHours--;
                        }

                        if (workingMinutes > 0) {

                                double hourlyRate = calculateRate(
                                                inspected,
                                                hourlyTarget);

                                result.add(new HourlyProductivityResponse(
                                                formatTimeSlot(currentHour, nextHour),
                                                inspected,
                                                round(hourlyTarget),
                                                round(hourlyRate)));

                                totalInspected += inspected;
                                totalTarget += hourlyTarget;
                        }

                        currentHour = nextHour;
                }

                return new LiveCalculation(
                                result,
                                totalInspected,
                                effectiveMinutes,
                                totalTarget);
        }

        private DailyProductivityResponse calculateDailyProductivity(
                        User user,
                        Attendance attendance,
                        int targetPerHour) {

                validateAttendance(attendance);

                if (attendance.getCheckOutAt() == null) {
                        throw new BadRequestException(
                                        "Attendance belum melakukan check-out.");
                }

                LocalDate date = attendance.getAttendanceDate();

                int effectiveMinutes = attendance.getEffectiveMinutes();
                int effectiveHours = effectiveMinutes / 60;

                int dailyTarget = targetPerHour * effectiveHours;

                List<Inspection> inspections = getDailyInspections(user, date);

                int totalInspected = calculateDailyInspected(
                                attendance,
                                inspections,
                                attendance.getCheckOutAt());

                double productivityRate = calculateRate(
                                totalInspected,
                                dailyTarget);

                int remainingQuantity = Math.max(
                                0,
                                dailyTarget - totalInspected);

                ProductivitySummaryResponse summary = new ProductivitySummaryResponse(
                                user.getUsername(),
                                user.getNama(),
                                user.getSection().name(),
                                date.toString(),
                                totalInspected,
                                effectiveMinutes,
                                (double) dailyTarget,
                                productivityRate,
                                remainingQuantity);

                List<HourlyProductivityResponse> productivityDetails;

                if (isPacking(user)) {
                        productivityDetails = createPackingDailyResponse(
                                        totalInspected,
                                        dailyTarget);
                } else {
                        productivityDetails = calculateDailyHourlyProductivity(
                                        attendance,
                                        inspections,
                                        targetPerHour,
                                        effectiveHours * 60);
                }

                return new DailyProductivityResponse(
                                summary,
                                productivityDetails);
        }

        private List<HourlyProductivityResponse> calculateDailyHourlyProductivity(
                        Attendance attendance,
                        List<Inspection> inspections,
                        int targetPerHour,
                        int targetEffectiveMinutes) {

                Map<Instant, Integer> inspectedByHour = groupInspectionsByHour(
                                attendance,
                                inspections);

                List<HourlyProductivityResponse> result = new ArrayList<>();

                Instant checkIn = attendance.getCheckInAt();
                Instant checkOut = attendance.getCheckOutAt();

                Instant currentHour = checkIn
                                .atZone(ZONE)
                                .truncatedTo(ChronoUnit.HOURS)
                                .toInstant();

                int remainingTargetHours = targetEffectiveMinutes / 60;

                while (currentHour.isBefore(checkOut)) {

                        Instant nextHour = currentHour.plus(1, ChronoUnit.HOURS);

                        Instant overlapStart = currentHour.isAfter(checkIn)
                                        ? currentHour
                                        : checkIn;

                        Instant overlapEnd = nextHour.isBefore(checkOut)
                                        ? nextHour
                                        : checkOut;

                        long workingMinutes = Math.max(
                                        0,
                                        ChronoUnit.MINUTES.between(overlapStart, overlapEnd));

                        int inspected = inspectedByHour.getOrDefault(
                                        currentHour,
                                        0);

                        boolean isFullHour = workingMinutes == 60;

                        double hourlyTarget = 0;

                        if (isFullHour && remainingTargetHours > 0) {
                                hourlyTarget = targetPerHour;
                                remainingTargetHours--;
                        }

                        if (workingMinutes > 0) {

                                double rate = calculateRate(inspected, hourlyTarget);

                                result.add(new HourlyProductivityResponse(
                                                formatTimeSlot(currentHour, nextHour),
                                                inspected,
                                                round(hourlyTarget),
                                                round(rate)));
                        }

                        currentHour = nextHour;
                }

                return result;
        }

        private ProductivitySummaryResponse calculateLiveSummary(
                        User user,
                        Attendance attendance,
                        List<Inspection> inspections,
                        int targetPerHour,
                        LocalDate today,
                        Instant now) {

                if (isPacking(user)) {

                        long elapsedMinutes = ChronoUnit.MINUTES.between(
                                        attendance.getCheckInAt(),
                                        now);

                        int breakMinutes = calculateBreakMinutes(elapsedMinutes);

                        int effectiveMinutes = (int) Math.max(
                                        0,
                                        elapsedMinutes - breakMinutes);

                        int effectiveHours = effectiveMinutes / 60;

                        double target = (double) targetPerHour * effectiveHours;

                        int inspected = calculateDailyInspected(
                                        attendance,
                                        inspections,
                                        now);

                        return createProductivitySummary(
                                        user,
                                        today,
                                        inspected,
                                        effectiveMinutes,
                                        target);
                }

                Instant completedUntil = now
                                .atZone(ZONE)
                                .truncatedTo(ChronoUnit.HOURS)
                                .toInstant();

                LiveCalculation calculation = calculateLiveHourlyProductivity(
                                attendance,
                                inspections,
                                targetPerHour,
                                completedUntil,
                                now);

                return createProductivitySummary(
                                user,
                                today,
                                calculation.totalInspected(),
                                calculation.effectiveMinutes(),
                                calculation.totalTarget());
        }

        private ProductivitySummaryResponse calculateDailySummary(
                        User user,
                        Attendance attendance,
                        List<Inspection> inspections,
                        LocalDate date,
                        int targetPerHour) {

                int effectiveMinutes = attendance.getEffectiveMinutes() != null
                                ? attendance.getEffectiveMinutes()
                                : 0;

                int effectiveHours = effectiveMinutes / 60;

                double target = (double) targetPerHour * effectiveHours;

                int inspected = calculateDailyInspected(
                                attendance,
                                inspections,
                                attendance.getCheckOutAt());

                return createProductivitySummary(
                                user,
                                date,
                                inspected,
                                effectiveMinutes,
                                target);
        }

        private ProductivitySummaryResponse createProductivitySummary(
                        User user,
                        LocalDate date,
                        int inspected,
                        int effectiveMinutes,
                        double target) {

                double rate = calculateRate(inspected, target);

                int remaining = Math.max(
                                0,
                                (int) Math.ceil(target - inspected));

                return new ProductivitySummaryResponse(
                                user.getUsername(),
                                user.getNama(),
                                user.getSection().name(),
                                date.toString(),
                                inspected,
                                effectiveMinutes,
                                round(target),
                                round(rate),
                                remaining);
        }

        private boolean isPacking(User user) {
                return user.getSection() == Section.PACKING;
        }

        private int calculateDailyInspected(
                        Attendance attendance,
                        List<Inspection> inspections,
                        Instant cutoff) {

                return inspections.stream()
                                .filter(i -> i.getCreatedAt() != null)
                                .filter(i -> !i.getCreatedAt().isBefore(
                                                attendance.getCheckInAt()))
                                .filter(i -> !i.getCreatedAt().isAfter(cutoff))
                                .mapToInt(i -> i.getInspectQuantity() != null
                                                ? i.getInspectQuantity()
                                                : 0)
                                .sum();
        }

        private List<HourlyProductivityResponse> createPackingDailyResponse(
                        int inspected,
                        double target) {

                return List.of(
                                new HourlyProductivityResponse(
                                                "Harian",
                                                inspected,
                                                round(target),
                                                round(calculateRate(inspected, target))));
        }

        public SectionProductivityPeriodSummaryResponse getSectionPeriodSummary(
                        String viewerUsername,
                        String sectionName,
                        LocalDate startDate,
                        LocalDate endDate) {

                SectionDailyRangeResult result = calculateSectionDailyRange(
                                viewerUsername,
                                sectionName,
                                startDate,
                                endDate);

                List<SectionProductivitySummaryResponse> dailySummaries = result.dailySummary();

                long totalInspected = dailySummaries.stream()
                                .mapToLong(
                                                SectionProductivitySummaryResponse::totalInspectedQuantity)
                                .sum();

                long totalTarget = dailySummaries.stream()
                                .mapToLong(
                                                SectionProductivitySummaryResponse::totalTargetQuantity)
                                .sum();

                int completedOperatorDays = dailySummaries.stream()
                                .mapToInt(
                                                SectionProductivitySummaryResponse::completedOperators)
                                .sum();

                double productivityRate = calculateRate(
                                totalInspected,
                                totalTarget);

                long remainingQuantity = Math.max(
                                0,
                                totalTarget - totalInspected);

                String resultSection = dailySummaries.isEmpty()
                                ? sectionName.trim().toUpperCase(Locale.ROOT)
                                : dailySummaries.get(0).section();

                return new SectionProductivityPeriodSummaryResponse(
                                resultSection,
                                startDate,
                                endDate,
                                result.totalOperators(),
                                completedOperatorDays,
                                totalInspected,
                                totalTarget,
                                round(productivityRate),
                                remainingQuantity);
        }

        private int calculateBreakMinutes(long workingMinutes) {

                if (workingMinutes >= 600) {
                        return 60;
                }

                return 30;
        }

        private SectionDailyRangeResult calculateSectionDailyRange(
                        String viewerUsername,
                        String sectionName,
                        LocalDate startDate,
                        LocalDate endDate) {

                Section section = validateProductivitySection(sectionName);

                validateSectionAccess(viewerUsername, section);
                validateDateRange(startDate, endDate);

                List<User> users = getSectionQcUsers(section);

                int totalOperators = users.size();

                List<String> userIds = users.stream()
                                .map(User::getId)
                                .toList();

                Map<String, List<ProductivitySummaryResponse>> dailyProductivity = new TreeMap<>();

                List<SectionProductivitySummaryResponse> dailySummary = new ArrayList<>();

                for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {

                        dailyProductivity.put(date.toString(), new ArrayList<>());
                }

                if (users.isEmpty()) {

                        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {

                                dailySummary.add(
                                                new SectionProductivitySummaryResponse(
                                                                section.name(),
                                                                date.toString(),
                                                                0, 0, 0, 0, 0, 0, 0));
                        }

                        return new SectionDailyRangeResult(
                                        dailyProductivity,
                                        dailySummary,
                                        0);
                }

                List<Attendance> attendances = attendanceRepository.findByUser_IdInAndAttendanceDateBetween(
                                userIds,
                                startDate,
                                endDate);

                Map<UserDateKey, Attendance> attendanceMap = new HashMap<>();

                for (Attendance attendance : attendances) {

                        UserDateKey key = new UserDateKey(
                                        attendance.getUser().getId(),
                                        attendance.getAttendanceDate());

                        attendanceMap.put(key, attendance);
                }

                Instant start = startDate
                                .atStartOfDay(ZONE)
                                .toInstant();

                Instant end = endDate
                                .plusDays(1)
                                .atStartOfDay(ZONE)
                                .toInstant();

                List<Inspection> inspections = inspectionRepository.findBySubmittedBy_IdInAndCreatedAtBetween(
                                userIds,
                                start,
                                end);

                Map<UserDateKey, List<Inspection>> inspectionMap = new HashMap<>();

                for (Inspection inspection : inspections) {

                        if (inspection.getCreatedAt() == null
                                        || inspection.getSubmittedBy() == null) {
                                continue;
                        }

                        LocalDate inspectionDate = inspection.getCreatedAt()
                                        .atZone(ZONE)
                                        .toLocalDate();

                        UserDateKey key = new UserDateKey(
                                        inspection.getSubmittedBy().getId(),
                                        inspectionDate);

                        inspectionMap.computeIfAbsent(
                                        key,
                                        k -> new ArrayList<>()).add(inspection);
                }

                int targetPerHour = getSectionTargetPerHour(section);

                for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {

                        int completedOperators = 0;
                        int totalInspected = 0;
                        double totalTarget = 0;

                        List<ProductivitySummaryResponse> operatorResults = dailyProductivity.get(date.toString());

                        for (User user : users) {

                                UserDateKey key = new UserDateKey(user.getId(), date);

                                Attendance attendance = attendanceMap.get(key);

                                if (!hasCompletedAttendance(attendance)) {
                                        continue;
                                }

                                List<Inspection> userInspections = inspectionMap.getOrDefault(key, List.of());

                                ProductivitySummaryResponse operatorSummary = calculateDailySummary(
                                                user,
                                                attendance,
                                                userInspections,
                                                date,
                                                targetPerHour);

                                operatorResults.add(operatorSummary);

                                totalInspected += valueOrZero(
                                                operatorSummary.inspectedQuantity());

                                totalTarget += valueOrZero(
                                                operatorSummary.targetQuantity());

                                completedOperators++;
                        }

                        double sectionRate = calculateRate(
                                        totalInspected,
                                        totalTarget);

                        int remainingQuantity = Math.max(
                                        0,
                                        (int) Math.ceil(totalTarget - totalInspected));

                        dailySummary.add(
                                        new SectionProductivitySummaryResponse(
                                                        section.name(),
                                                        date.toString(),
                                                        completedOperators,
                                                        0,
                                                        completedOperators,
                                                        totalInspected,
                                                        (int) Math.round(totalTarget),
                                                        round(sectionRate),
                                                        remainingQuantity));
                }

                return new SectionDailyRangeResult(
                                dailyProductivity,
                                dailySummary,
                                totalOperators);
        }

        public Map<String, List<ProductivitySummaryResponse>> getSectionDailyProductivityRange(
                        String viewerUsername,
                        String sectionName,
                        LocalDate startDate,
                        LocalDate endDate) {

                return calculateSectionDailyRange(
                                viewerUsername,
                                sectionName,
                                startDate,
                                endDate).dailyProductivity();
        }

        public List<SectionProductivitySummaryResponse> getSectionDailySummaryRange(
                        String viewerUsername,
                        String sectionName,
                        LocalDate startDate,
                        LocalDate endDate) {

                return calculateSectionDailyRange(
                                viewerUsername,
                                sectionName,
                                startDate,
                                endDate).dailySummary();
        }

        private Map<Instant, Integer> groupInspectionsByHour(
                        Attendance attendance,
                        List<Inspection> inspections,
                        Instant now) {

                Map<Instant, Integer> inspectedByHour = new TreeMap<>();

                for (Inspection inspection : inspections) {

                        Instant createdAt = inspection.getCreatedAt();

                        if (createdAt == null
                                        || createdAt.isBefore(attendance.getCheckInAt())
                                        || createdAt.isAfter(now)) {
                                continue;
                        }

                        if (attendance.getCheckOutAt() != null
                                        && createdAt.isAfter(attendance.getCheckOutAt())) {
                                continue;
                        }

                        InspectionSlot slot = parseInspectionSlot(inspection);

                        if (slot == null
                                        || !slot.end().isAfter(attendance.getCheckInAt())) {
                                continue;
                        }

                        if (attendance.getCheckOutAt() != null
                                        && slot.start().isAfter(attendance.getCheckOutAt())) {
                                continue;
                        }

                        int quantity = inspection.getInspectQuantity() != null
                                        ? inspection.getInspectQuantity()
                                        : 0;

                        inspectedByHour.merge(
                                        slot.start(),
                                        quantity,
                                        Integer::sum);
                }

                return inspectedByHour;
        }

        private Map<Instant, Integer> groupInspectionsByHour(
                        Attendance attendance,
                        List<Inspection> inspections) {

                Instant cutoff = attendance.getCheckOutAt() != null
                                ? attendance.getCheckOutAt()
                                : Instant.now();

                return groupInspectionsByHour(
                                attendance,
                                inspections,
                                cutoff);
        }

        private InspectionSlot parseInspectionSlot(Inspection inspection) {

                String timeSlot = inspection.getInspectionTimeSlot();

                if (timeSlot == null
                                || timeSlot.isBlank()
                                || inspection.getCreatedAt() == null) {
                        return null;
                }

                try {

                        String[] parts = timeSlot.split("\\s*-\\s*");

                        if (parts.length != 2) {
                                return null;
                        }

                        LocalDate inspectionDate = inspection.getCreatedAt()
                                        .atZone(ZONE)
                                        .toLocalDate();

                        LocalTime startTime = LocalTime.parse(parts[0].trim());
                        LocalTime endTime = LocalTime.parse(parts[1].trim());

                        LocalDateTime startDateTime = LocalDateTime.of(inspectionDate, startTime);

                        LocalDateTime endDateTime = LocalDateTime.of(inspectionDate, endTime);

                        if (!endDateTime.isAfter(startDateTime)) {
                                endDateTime = endDateTime.plusDays(1);
                        }

                        Instant start = startDateTime
                                        .atZone(ZONE)
                                        .toInstant();

                        Instant end = endDateTime
                                        .atZone(ZONE)
                                        .toInstant();

                        return new InspectionSlot(start, end);

                } catch (Exception e) {
                        return null;
                }
        }

        private String formatTimeSlot(Instant start, Instant end) {

                return start.atZone(ZONE).format(HOUR_FORMATTER)
                                + "-"
                                + end.atZone(ZONE).format(HOUR_FORMATTER);
        }

        private User getUser(String username) {

                return userRepository.findByUsername(username)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "User tidak ditemukan."));
        }

        private int getTargetPerHour(User user) {

                SectionProductivityTarget targetConfig = targetRepository.findBySectionAndActiveTrue(user.getSection())
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Target produktivitas section belum dikonfigurasi."));

                return targetConfig.getTargetPerHour();
        }

        private int getSectionTargetPerHour(Section section) {

                SectionProductivityTarget targetConfig = targetRepository.findBySectionAndActiveTrue(section)
                                .orElseThrow(() -> new ResourceNotFoundException(
                                                "Target produktivitas section belum dikonfigurasi."));

                return targetConfig.getTargetPerHour();
        }

        private List<Inspection> getDailyInspections(
                        User user,
                        LocalDate date) {

                Instant startOfDay = date
                                .atStartOfDay(ZONE)
                                .toInstant();

                Instant endOfDay = date
                                .plusDays(1)
                                .atStartOfDay(ZONE)
                                .toInstant();

                return inspectionRepository
                                .findBySubmittedBy_IdAndCreatedAtBetween(
                                                user.getId(),
                                                startOfDay,
                                                endOfDay);
        }

        private void validateAttendance(Attendance attendance) {

                if (attendance.getCheckInAt() == null) {
                        throw new BadRequestException(
                                        "Data check-in tidak ditemukan.");
                }

                if (attendance.getCheckOutAt() != null
                                && !attendance.getCheckOutAt().isAfter(
                                                attendance.getCheckInAt())) {

                        throw new BadRequestException(
                                        "Waktu check-out tidak valid.");
                }
        }

        private boolean hasCompletedAttendance(Attendance attendance) {

                return attendance != null
                                && attendance.getCheckInAt() != null
                                && attendance.getCheckOutAt() != null
                                && attendance.getCheckOutAt().isAfter(
                                                attendance.getCheckInAt());
        }

        private boolean hasActiveAttendance(
                        Attendance attendance,
                        Instant now) {

                return attendance != null
                                && attendance.getCheckInAt() != null
                                && attendance.getCheckOutAt() == null
                                && attendance.getCheckInAt().isBefore(now);
        }

        private List<User> getSectionQcUsers(Section section) {

                return userRepository.findBySection(section)
                                .stream()
                                .filter(user -> user.getRole() == Role.USER)
                                .sorted(Comparator.comparing(
                                                User::getNama,
                                                Comparator.nullsLast(
                                                                String.CASE_INSENSITIVE_ORDER)))
                                .toList();
        }

        private Map<String, Attendance> getAttendanceMap(
                        List<User> users,
                        LocalDate date) {

                List<String> userIds = users.stream()
                                .map(User::getId)
                                .toList();

                if (userIds.isEmpty()) {
                        return Map.of();
                }

                List<Attendance> attendances = attendanceRepository.findByUser_IdInAndAttendanceDateBetween(
                                userIds,
                                date,
                                date);

                Map<String, Attendance> result = new HashMap<>();

                for (Attendance attendance : attendances) {
                        result.put(
                                        attendance.getUser().getId(),
                                        attendance);
                }

                return result;
        }

        private Map<String, List<Inspection>> getInspectionMap(
                        List<User> users,
                        LocalDate date) {

                List<String> userIds = users.stream()
                                .map(User::getId)
                                .toList();

                if (userIds.isEmpty()) {
                        return Map.of();
                }

                Instant start = date
                                .atStartOfDay(ZONE)
                                .toInstant();

                Instant end = date
                                .plusDays(1)
                                .atStartOfDay(ZONE)
                                .toInstant();

                List<Inspection> inspections = inspectionRepository.findBySubmittedBy_IdInAndCreatedAtBetween(
                                userIds,
                                start,
                                end);

                Map<String, List<Inspection>> result = new HashMap<>();

                for (Inspection inspection : inspections) {

                        if (inspection.getSubmittedBy() == null) {
                                continue;
                        }

                        String userId = inspection.getSubmittedBy().getId();

                        result.computeIfAbsent(
                                        userId,
                                        key -> new ArrayList<>()).add(inspection);
                }

                return result;
        }

        private Pageable sortUsersByName(Pageable pageable) {

                return PageRequest.of(
                                pageable.getPageNumber(),
                                Math.min(pageable.getPageSize(), 100),
                                Sort.by(
                                                Sort.Order.asc("nama").ignoreCase(),
                                                Sort.Order.asc("id")));
        }

        private void validateDateRange(
                        LocalDate startDate,
                        LocalDate endDate) {

                if (startDate == null || endDate == null) {
                        throw new BadRequestException(
                                        "Start date dan end date wajib diisi.");
                }

                if (startDate.isAfter(endDate)) {
                        throw new BadRequestException(
                                        "Start date tidak boleh melebihi end date.");
                }
        }

        private int valueOrZero(Integer value) {
                return value != null ? value : 0;
        }

        private double valueOrZero(Double value) {
                return value != null ? value : 0.0;
        }

        private double calculateRate(double inspected, double target) {

                if (target <= 0) {
                        return 0;
                }

                return inspected / target * 100.0;
        }

        private double round(double value) {
                return Math.round(value * 100.0) / 100.0;
        }

        private record InspectionSlot(
                        Instant start,
                        Instant end) {
        }

        private record LiveCalculation(
                        List<HourlyProductivityResponse> hourly,
                        int totalInspected,
                        int effectiveMinutes,
                        double totalTarget) {
        }

        private record LiveProductivityResult(
                        ProductivitySummaryResponse summary,
                        List<HourlyProductivityResponse> hourly) {
        }

        private record UserDateKey(
                        String userId,
                        LocalDate date) {
        }

        private record SectionDailyRangeResult(
                        Map<String, List<ProductivitySummaryResponse>> dailyProductivity,
                        List<SectionProductivitySummaryResponse> dailySummary,
                        int totalOperators) {
        }
}
