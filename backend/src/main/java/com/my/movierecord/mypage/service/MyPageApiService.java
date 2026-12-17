package com.my.movierecord.mypage.service;

import com.my.movierecord.api.generated.model.CurrentUser;
import com.my.movierecord.api.generated.model.EmotionShare;
import com.my.movierecord.api.generated.model.MonthlyRecordCount;
import com.my.movierecord.api.generated.model.MyStats;
import com.my.movierecord.api.generated.model.RecordEmotion;
import com.my.movierecord.auth.api.CurrentUsers;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.NicknameChangeService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.common.api.UnauthenticatedException;
import com.my.movierecord.record.stats.MyPageStats;
import com.my.movierecord.record.stats.MyPageStatsService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * 마이페이지 API({@code /api/me/stats}, {@code /api/me/nickname*}). 요청한 사용자를 확정하고 결과를 응답 모델로 바꾼다. 집계는
 * 서버 렌더링 화면과 같은 {@link MyPageStatsService}가 한다.
 *
 * <p>사용자는 아이디로 DB 에서 다시 읽고, 없거나 활성 상태가 아니면 비로그인으로 본다({@code GET /api/me}와 같은 기준).
 *
 * <p>이 클래스에는 트랜잭션을 두지 않는다({@link NicknameChangeService} 참고).
 */
@Service
@RequiredArgsConstructor
public class MyPageApiService {

    private final UserRepository userRepository;
    private final UserService userService;
    private final NicknameChangeService nicknameChangeService;
    private final MyPageStatsService myPageStatsService;

    /** @throws UnauthenticatedException 로그인하지 않았을 때(이 클래스의 다른 메서드도 같다) */
    public MyStats stats(@Nullable String username) {
        return toMyStats(myPageStatsService.getStats(requireActiveUser(username).getId()));
    }

    public CurrentUser changeNickname(@Nullable String username, String nickname) {
        nicknameChangeService.change(requireActiveUser(username).getId(), nickname);
        return CurrentUsers.from(requireActiveUser(username));
    }

    /** 지금 내 닉네임은 쓸 수 있는 것으로 본다. 형식은 검사하지 않는다. */
    public boolean isNicknameAvailable(@Nullable String username, String nickname) {
        return userService.isNicknameAvailable(nickname, requireActiveUser(username).getId());
    }

    private User requireActiveUser(@Nullable String username) {
        return Optional.ofNullable(username)
                .flatMap(userRepository::findByUsername)
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new UnauthenticatedException("no active user for this request"));
    }

    /** 서버 렌더링 화면은 기록이 없을 때의 평균을 0 으로 받지만, API 는 값이 없다는 뜻의 null 로 준다. */
    private static MyStats toMyStats(MyPageStats stats) {
        Double averageRating = stats.totalCount() == 0 ? null : stats.averageRating().doubleValue();
        return new MyStats(
                stats.totalCount(), stats.yearlyCount(), stats.monthlyCount(),
                averageRating, stats.tasteMatchRate(),
                stats.monthlyCounts().stream()
                        .map(point -> new MonthlyRecordCount(point.yearMonth().toString(), point.count()))
                        .toList(),
                stats.emotionSegments().stream()
                        .map(segment -> new EmotionShare(RecordEmotion.fromValue(segment.emotion().name()),
                                segment.count(), segment.percent()))
                        .toList());
    }
}
