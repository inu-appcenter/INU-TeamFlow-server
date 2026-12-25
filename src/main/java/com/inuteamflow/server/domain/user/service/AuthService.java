package com.inuteamflow.server.domain.user.service;

import com.inuteamflow.server.domain.event.service.MyEventService;
import com.inuteamflow.server.domain.user.dto.request.LoginRequest;
import com.inuteamflow.server.domain.user.dto.request.SignupRequest;
import com.inuteamflow.server.domain.user.dto.request.VerifySchoolRequest;
import com.inuteamflow.server.domain.user.dto.response.AvailabilityResponse;
import com.inuteamflow.server.domain.user.dto.response.MyInfoResponse;
import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.entity.UserDetailsImpl;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.enums.UserConstants;
import com.inuteamflow.server.domain.user.repository.SchoolLoginRepository;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import com.inuteamflow.server.global.enums.ClientType;
import com.inuteamflow.server.global.exception.error.CustomErrorCode;
import com.inuteamflow.server.global.exception.error.RestApiException;
import com.inuteamflow.server.global.jwt.JwtTokenProvider;
import com.inuteamflow.server.global.jwt.TokenResponse;
import com.inuteamflow.server.global.jwt.refresh.RefreshToken;
import com.inuteamflow.server.global.jwt.refresh.RefreshTokenRepository;
import com.inuteamflow.server.global.s3.S3Service;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final S3Service s3Service;
    private final UserRepository userRepository;
    private final ObjectProvider<SchoolLoginRepository> schoolLoginRepositoryProvider;
    private final JwtTokenProvider jwtTokenProvider;
    private final BCryptPasswordEncoder bCryptPasswordEncoder;
    private final AuthenticationManagerBuilder authenticationManagerBuilder;
    private final RefreshTokenRepository refreshTokenRepository;
    private final MyEventService myEventService;

    /**
     * 새로운 사용자를 가입시킨다.
     *
     * @param request 가입할 사용자 정보
     * @return 가입된 사용자 정보
     * @throws RestApiException 아이디, 이메일 또는 닉네임이 이미 사용 중인 경우
     */
    @Transactional
    public MyInfoResponse signUp(SignupRequest request) {
        if (userRepository.findByUsername(request.getUsername()).isPresent()) {
            throw new RestApiException(CustomErrorCode.USER_USERNAME_CONFLICT);
        }

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new RestApiException(CustomErrorCode.USER_EMAIL_CONFLICT);
        }

        if (userRepository.existsByName(request.getName())) {
            throw new RestApiException(CustomErrorCode.USER_NAME_CONFLICT);
        }

        User user = User.create(request, bCryptPasswordEncoder.encode(request.getPassword()));
        String imageUrl = s3Service.getImageUrl(user.getImageKey());

        User savedUser;
        try {
            savedUser = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // 중복 검사 이후 동시 요청이 같은 닉네임을 먼저 저장한 경우
            if (User.isNameConflict(e)) {
                throw new RestApiException(CustomErrorCode.USER_NAME_CONFLICT);
            }
            throw e;
        }
        myEventService.createWelcomeEvents(savedUser);

        return MyInfoResponse.of(savedUser, imageUrl);
    }

    /**
     * 닉네임을 사용할 수 있는지 확인한다.
     *
     * <p>가입·수정과 같은 규칙으로 앞뒤 공백을 제거한 뒤 확인한다. 확인 이후 다른 사용자가 먼저 가입할 수 있으므로
     * 가입·수정 시의 중복 검사를 대신하지 않는다.</p>
     *
     * @param name 확인할 닉네임
     * @return 닉네임 사용 가능 여부
     * @throws RestApiException 닉네임이 비어 있거나 최대 길이를 넘는 경우
     */
    public AvailabilityResponse checkNameAvailability(String name) {
        String nickname = name.strip();
        if (nickname.isEmpty() || nickname.length() > UserConstants.NAME_MAX_LENGTH) {
            throw new RestApiException(CustomErrorCode.COMMON_INVALID_REQUEST);
        }
        return AvailabilityResponse.of(!userRepository.existsByName(nickname));
    }

    /**
     * 아이디를 사용할 수 있는지 확인한다.
     *
     * <p>가입과 같은 규칙으로 공백 제거 없이 입력값 그대로 확인한다. 확인 이후 다른 사용자가 먼저 가입할 수 있으므로
     * 가입 시의 중복 검사를 대신하지 않는다.</p>
     *
     * @param username 확인할 아이디
     * @return 아이디 사용 가능 여부
     * @throws RestApiException 아이디가 비어 있는 경우
     */
    public AvailabilityResponse checkUsernameAvailability(String username) {
        if (username.isBlank()) {
            throw new RestApiException(CustomErrorCode.COMMON_INVALID_REQUEST);
        }
        return AvailabilityResponse.of(!userRepository.existsByUsername(username));
    }

    /**
     * 사용자 자격 증명을 검증하고 토큰을 발급한다.
     *
     * <p>정지/영구정지된 사용자는 {@link UserDetailsImpl#isAccountNonLocked()}에 의해 동일하게
     * {@link LockedException}으로 처리되므로, 실제 상태를 다시 조회해 임시 정지와 영구정지를 구분한다.</p>
     *
     * @param request 로그인 자격 증명
     * @param clientType 리프레시 토큰 유효기간을 정할 클라이언트 타입
     * @return 발급된 액세스 토큰과 리프레시 토큰
     * @throws RestApiException 임시 정지 또는 영구정지된 사용자인 경우
     */
    @Transactional
    public TokenResponse login(LoginRequest request, ClientType clientType) {
        Authentication authentication;
        try {
            authentication = authenticationManagerBuilder
                    .getObject()
                    .authenticate(
                            new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword()));
        } catch (LockedException e) {
            throw resolveLockedUserException(request.getUsername());
        }
        return jwtTokenProvider.generateToken(authentication, clientType);
    }

    /**
     * 계정 잠김으로 로그인이 거부된 사용자의 실제 제재 상태(임시 정지/영구정지)를 조회해 알맞은 예외를 반환한다.
     *
     * @param username 로그인을 시도한 사용자의 아이디
     * @return 사용자 상태에 맞는 {@link RestApiException}
     */
    private RestApiException resolveLockedUserException(String username) {
        User user = userRepository.findByUsername(username).orElse(null);
        if (user != null && user.getRole() == Role.BANNED) {
            return new RestApiException(CustomErrorCode.USER_BANNED);
        }
        if (user != null && user.getSuspendedUntil() != null) {
            long remainingDays = Duration.between(LocalDateTime.now(ZoneId.systemDefault()), user.getSuspendedUntil())
                            .toDays()
                    + 1;
            String until = user.getSuspendedUntil().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            return new RestApiException(
                    CustomErrorCode.USER_SUSPENDED,
                    "임시 정지된 사용자입니다. (해제일: " + until + ", 남은 기간: " + remainingDays + "일)");
        }
        return new RestApiException(CustomErrorCode.USER_SUSPENDED);
    }

    /**
     * 리프레시 토큰으로 토큰을 재발급한다.
     *
     * <p>저장된 리프레시 토큰의 클라이언트 타입으로 새 토큰을 발급하므로, 유효기간은 재발급 시점부터 다시 시작된다.</p>
     *
     * @param refreshToken 재발급에 사용할 리프레시 토큰
     * @return 재발급된 액세스 토큰과 리프레시 토큰
     * @throws RestApiException 리프레시 토큰이 만료되었거나 유효하지 않은 경우,
     *                          또는 리프레시 토큰을 찾을 수 없거나 저장된 토큰과 일치하지 않는 경우,
     *                          또는 사용자를 찾을 수 없는 경우
     */
    @Transactional
    public TokenResponse reissue(String refreshToken) {
        jwtTokenProvider.validateToken(refreshToken);

        RefreshToken savedRefreshToken = refreshTokenRepository
                .findByRefreshToken(refreshToken)
                .orElseThrow(() -> new RestApiException(CustomErrorCode.JWT_REFRESH_NOT_FOUND));

        if (!savedRefreshToken.getRefreshToken().equals(refreshToken)) {
            throw new RestApiException(CustomErrorCode.JWT_REFRESH_NOT_MATCH);
        }

        User user = userRepository
                .findById(savedRefreshToken.getUserId())
                .orElseThrow(() -> new RestApiException(CustomErrorCode.USER_NOT_FOUND));
        return jwtTokenProvider.generateTokenByUsername(user.getUsername(), savedRefreshToken.getClientType());
    }

    /**
     * 리프레시 토큰을 삭제해 더 이상 재발급에 사용할 수 없게 한다.
     *
     * <p>토큰이 없거나 이미 삭제된 경우에도 로그아웃은 성공으로 처리한다.</p>
     *
     * @param refreshToken 무효화할 리프레시 토큰
     */
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null) {
            return;
        }
        refreshTokenRepository.findByRefreshToken(refreshToken).ifPresent(refreshTokenRepository::delete);
    }

    /**
     * 로그인한 사용자의 재학 여부를 인증한다.
     *
     * <p>학교 포털 인증에 성공하고 학번이 중복되지 않은 경우 사용자에게 학번을 등록한다.</p>
     *
     * @param user 재학 여부를 인증할 사용자
     * @param request 학교 포털 인증 정보
     * @return 재학 인증이 반영된 사용자 정보
     * @throws RestApiException 이미 재학 인증을 완료했거나 학교 인증 기능을 사용할 수 없는 경우,
     *                          또는 포털 인증에 실패하거나 학번이 이미 사용 중인 경우,
     *                          또는 사용자를 찾을 수 없는 경우
     */
    @Transactional
    public MyInfoResponse verifySchool(User user, VerifySchoolRequest request) {
        if (user.getIsSchoolVerified()) {
            throw new RestApiException(CustomErrorCode.USER_SCHOOL_ALREADY_VERIFIED);
        }

        SchoolLoginRepository schoolLoginRepository = schoolLoginRepositoryProvider.getIfAvailable();
        if (schoolLoginRepository == null) {
            throw new RestApiException(CustomErrorCode.USER_SCHOOL_VERIFY_UNAVAILABLE);
        }

        String loginCheckResult =
                schoolLoginRepository.loginCheck(request.getStudentNumber(), request.getPortalPassword());

        if (loginCheckResult == null || "N".equalsIgnoreCase(loginCheckResult.trim())) {
            throw new RestApiException(CustomErrorCode.USER_SCHOOL_VERIFY_FAILED);
        }

        if (userRepository.existsByStudentNumber(request.getStudentNumber())) {
            throw new RestApiException(CustomErrorCode.USER_STUDENT_NUMBER_CONFLICT);
        }

        User requester = userRepository
                .findById(user.getUserId())
                .orElseThrow(() -> new RestApiException(CustomErrorCode.USER_NOT_FOUND));
        requester.verifySchool(request.getStudentNumber());

        String imageUrl = s3Service.getImageUrl(requester.getImageKey());
        return MyInfoResponse.of(requester, imageUrl);
    }
}
