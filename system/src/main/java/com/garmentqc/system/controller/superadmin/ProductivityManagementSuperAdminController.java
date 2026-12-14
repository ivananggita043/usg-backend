
package com.garmentqc.system.controller.superadmin;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.garmentqc.system.dto.DailyProductivityResponse;
import com.garmentqc.system.dto.HourlyProductivityResponse;
import com.garmentqc.system.dto.ProductivitySummaryResponse;
import com.garmentqc.system.dto.SectionProductivityPeriodSummaryResponse;
import com.garmentqc.system.dto.SectionProductivitySummaryResponse;
import com.garmentqc.system.service.ProductivityService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/super-admin/management/productivity")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN')")
public class ProductivityManagementSuperAdminController {

        private final ProductivityService productivityService;

        // @GetMapping("/section/{section}/daily")
        // public List<ProductivitySummaryResponse> getDailyBySection(Authentication
        // authentication,
        // @PathVariable String section,
        // @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date)
        // {
        // return
        // productivityService.getSectionDailyProductivity(authentication.getName(),
        // section, date);
        // }

        // @GetMapping("/section/{section}/daily/summary")
        // public SectionProductivitySummaryResponse getDailySectionSummary(
        // Authentication authentication,
        // @PathVariable String section,
        // @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date)
        // {

        // return productivityService.getSectionDailySummary(
        // authentication.getName(),
        // section,
        // date);
        // }

        // @GetMapping("/{userId}/daily")
        // public DailyProductivityResponse getDaily(Authentication authentication,
        // @PathVariable String userId,
        // @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date)
        // {
        // return
        // productivityService.getDailyProductivityForAdmin(authentication.getName(),
        // userId, date);
        // }

        @GetMapping("/{section}/live")
        public List<ProductivitySummaryResponse> getLiveBySection(Authentication authentication,
                        @PathVariable String section) {
                return productivityService.getSectionLiveProductivity(authentication.getName(), section);
        }

        @GetMapping("/{section}/live/summary")
        public SectionProductivitySummaryResponse getLiveSectionSummary(Authentication authentication,
                        @PathVariable String section) {

                return productivityService.getSectionLiveSummary(
                                authentication.getName(),
                                section);
        }

        @GetMapping("/{userId}/live/summary")
        public ProductivitySummaryResponse getLiveSummary(Authentication authentication, @PathVariable String userId) {
                return productivityService.getLiveProductivitySummaryForAdmin(authentication.getName(), userId);
        }

        @GetMapping("/{userId}/live/hourly")
        public List<HourlyProductivityResponse> getLiveHourly(Authentication authentication,
                        @PathVariable String userId) {
                return productivityService.getLiveHourlyProductivityForAdmin(authentication.getName(), userId);
        }

        @GetMapping("/{section}/section/daily/period")
        public Map<String, List<ProductivitySummaryResponse>> getDailyBySectionRange(
                        Authentication authentication,
                        @PathVariable String section,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

                return productivityService.getSectionDailyProductivityRange(
                                authentication.getName(),
                                section,
                                startDate,
                                endDate);
        }

        @GetMapping("/{section}/daily/summary/period")
        public List<SectionProductivitySummaryResponse> getDailySectionSummaryRange(
                        Authentication authentication,
                        @PathVariable String section,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

                return productivityService.getSectionDailySummaryRange(
                                authentication.getName(),
                                section,
                                startDate,
                                endDate);
        }

        @GetMapping("/{userId}/daily/period")
        public List<DailyProductivityResponse> getDailyRange(
                        Authentication authentication,
                        @PathVariable String userId,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

                return productivityService.getDailyProductivityRange(
                                userId,
                                startDate,
                                endDate);
        }

        @GetMapping("/{section}/daily/summary/period/total")
        public SectionProductivityPeriodSummaryResponse getTotalPeriodSummary(
                        Authentication authentication,
                        @PathVariable String section,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

                return productivityService.getSectionPeriodSummary(
                                authentication.getName(),
                                section,
                                startDate,
                                endDate);
        }

        @GetMapping("/all/summary/live")
        public SectionProductivitySummaryResponse getAllSectionLiveSummary(
                        Authentication authentication) {

                return productivityService.getAllSectionLiveSummary(
                                authentication.getName());
        }

        @GetMapping("/all/summary/period/total")
        public SectionProductivityPeriodSummaryResponse getAllSectionPeriodSummary(
                        Authentication authentication,

                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,

                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

                return productivityService.getAllSectionPeriodSummary(
                                authentication.getName(),
                                startDate,
                                endDate);
        }

        @GetMapping("/{section}/live/paginated")
        public Page<ProductivitySummaryResponse> getLiveBySectionPaginated(
                        Authentication authentication,
                        @PathVariable String section,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(defaultValue = "checkInAt") String sortBy,
                        @RequestParam(defaultValue = "asc") String direction) {

                Pageable pageable = PageRequest.of(
                                page,
                                Math.min(size, 100),
                                Sort.by(
                                                "desc".equalsIgnoreCase(direction)
                                                                ? Sort.Direction.DESC
                                                                : Sort.Direction.ASC,
                                                sortBy));

                return productivityService.getSectionLiveProductivityPaginated(
                                authentication.getName(),
                                section,
                                pageable);
        }

        @GetMapping("/{section}/daily/paginated")
        public Page<ProductivitySummaryResponse> getDailyBySectionPaginated(
                        Authentication authentication,
                        @PathVariable String section,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(defaultValue = "checkInAt") String sortBy,
                        @RequestParam(defaultValue = "asc") String direction) {

                Pageable pageable = PageRequest.of(
                                page,
                                Math.min(size, 100),
                                Sort.by(
                                                "desc".equalsIgnoreCase(direction)
                                                                ? Sort.Direction.DESC
                                                                : Sort.Direction.ASC,
                                                sortBy));

                return productivityService.getSectionDailyProductivityPaginated(
                                authentication.getName(),
                                section,
                                startDate,
                                endDate,
                                pageable);
        }
}
