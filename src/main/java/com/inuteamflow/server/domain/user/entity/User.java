package com.inuteamflow.server.domain.user.entity;

import com.inuteamflow.server.domain.user.dto.request.SignupRequest;
import com.inuteamflow.server.domain.user.dto.request.UserUpdateRequest;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.enums.UserConstants;
import com.inuteamflow.server.global.BaseTimeEntity;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

@Getter
@Entity
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "username", nullable = false, unique = true)
    private String username;

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "password", nullable = false)
    private String password;

    @Column(name = "name", nullable = false, unique = true)
    private String name;

    @Column(name = "department", nullable = false)
    @Enumerated(EnumType.STRING)
    private Department department;

    @Column(name = "student_number", unique = true)
    private String studentNumber;

    @Column(name = "is_school_verified")
    private Boolean isSchoolVerified;

    @Column(name = "role", nullable = false)
    @Enumerated(EnumType.STRING)
    private Role role;

    @Column(name = "image_key")
    private String imageKey;

    @Column(name = "suspended_until")
    private LocalDateTime suspendedUntil;

    @Builder
    private User(
            String username,
            String email,
            String password,
            String name,
            Department department,
            String studentNumber,
            Boolean isSchoolVerified,
            Role role,
            String imageKey) {
        this.username = username;
        this.email = email;
        this.password = password;
        this.name = name;
        this.department = department;
        this.studentNumber = studentNumber;
        this.isSchoolVerified = isSchoolVerified;
        this.role = role;
        this.imageKey = imageKey;
    }

    public static User create(SignupRequest request, String encode) {
        return User.builder()
                .username(request.getUsername())
                .email(request.getEmail())
                .password(encode)
                .name(request.getName())
                .department(request.getDepartment())
                .studentNumber(null)
                .isSchoolVerified(false)
                .role(Role.USER)
                .imageKey(request.getImageKey())
                .build();
    }

    public void update(UserUpdateRequest request, String encodedPassword) {
        if (encodedPassword != null) {
            this.password = encodedPassword;
        }
        this.email = request.getEmail();
        this.name = request.getName();
        this.department = request.getDepartment();
        this.imageKey = request.getImageKey();
    }

    /**
     * 저장 실패 원인이 닉네임 unique 제약 위반인지 확인한다.
     *
     * @param e 저장 중 발생한 무결성 위반 예외
     * @return 닉네임 unique 제약 위반이면 true
     */
    public static boolean isNameConflict(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException cause
                && cause.getConstraintName() != null
                && cause.getConstraintName().toLowerCase(Locale.ROOT).contains(UserConstants.NAME_UNIQUE_CONSTRAINT);
    }

    public void verifySchool(String studentNumber) {
        this.studentNumber = studentNumber;
        this.isSchoolVerified = true;
    }

    public boolean isSuspended() {
        return suspendedUntil != null
                && LocalDateTime.now(ZoneId.systemDefault()).isBefore(suspendedUntil);
    }

    public void suspend(LocalDateTime suspendedUntil) {
        this.suspendedUntil = suspendedUntil;
    }

    public void unsuspend() {
        this.suspendedUntil = null;
    }

    public void ban() {
        this.role = Role.BANNED;
    }

    public void unban() {
        this.role = Role.USER;
    }
}
