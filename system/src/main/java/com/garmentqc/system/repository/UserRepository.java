
package com.garmentqc.system.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.garmentqc.system.enums.Role;
import com.garmentqc.system.enums.Section;
import com.garmentqc.system.model.User;

public interface UserRepository extends JpaRepository<User, String> {

  Optional<User> findByUsername(String username);

  boolean existsByUsername(String username);

  List<User> findBySection(Section section);

  Page<User> findBySection(Section section, Pageable pageable);

  List<User> findBySectionIn(List<Section> sections);

  @Query("""
      SELECT u FROM User u
      WHERE (:section IS NULL OR u.section = :section)
      AND (
          :lineId IS NULL OR EXISTS (
              SELECT ul.id FROM UserLine ul
              WHERE ul.user = u
              AND ul.line.id = :lineId
          )
      )
      """)
  Page<User> findAllFiltered(@Param("section") Section section, @Param("lineId") String lineId, Pageable pageable);

  @Query("""
      SELECT u FROM User u
      WHERE u.role = :role
        AND u.section = :section
      ORDER BY u.nama ASC
      """)
  Page<User> findQcUsersBySection(@Param("role") Role role, @Param("section") Section section, Pageable pageable);

  @Query(value = """
      SELECT u FROM User u
      WHERE u.role = :role
        AND u.section = :section
        AND EXISTS (
            SELECT a.id
            FROM Attendance a
            WHERE a.user = u
              AND a.attendanceDate = :date
              AND a.checkInAt IS NOT NULL
              AND a.checkOutAt IS NOT NULL
              AND a.checkOutAt > a.checkInAt
        )
      """, countQuery = """
      SELECT COUNT(u) FROM User u
      WHERE u.role = :role
        AND u.section = :section
        AND EXISTS (
            SELECT a.id
            FROM Attendance a
            WHERE a.user = u
              AND a.attendanceDate = :date
              AND a.checkInAt IS NOT NULL
              AND a.checkOutAt IS NOT NULL
              AND a.checkOutAt > a.checkInAt
        )
      """)
  Page<User> findUsersWithCompletedAttendance(
      @Param("role") Role role,
      @Param("section") Section section,
      @Param("date") LocalDate date,
      Pageable pageable);

  @Query(value = """
      SELECT u FROM User u
      WHERE u.role = :role
        AND u.section = :section
        AND EXISTS (
            SELECT a.id
            FROM Attendance a
            WHERE a.user = u
              AND a.attendanceDate = :date
              AND a.checkInAt IS NOT NULL
              AND a.checkOutAt IS NULL
        )
      """, countQuery = """
      SELECT COUNT(u) FROM User u
      WHERE u.role = :role
        AND u.section = :section
        AND EXISTS (
            SELECT a.id
            FROM Attendance a
            WHERE a.user = u
              AND a.attendanceDate = :date
              AND a.checkInAt IS NOT NULL
              AND a.checkOutAt IS NULL
        )
      """)
  Page<User> findUsersWithActiveAttendance(
      @Param("role") Role role,
      @Param("section") Section section,
      @Param("date") LocalDate date,
      Pageable pageable);
}
