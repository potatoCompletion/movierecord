package com.my.movierecord.auth.service;

import com.my.movierecord.auth.exception.NicknameAlreadyExistsException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 닉네임 변경 API 의 중복 판정. 먼저 조회로 거르고, 확인과 저장 사이에 다른 사용자가 같은 닉네임을 저장한 경우는 UNIQUE 제약
 * ({@code uk_users_nickname}) 위반을 같은 {@link NicknameAlreadyExistsException}으로 바꾼다. 그래서 두 경우 모두 409 다.
 *
 * <p>트랜잭션 안에서 부르지 않는다. 변경 SQL 은 {@link UserService#updateNickname}의 트랜잭션이 커밋할 때 나가므로, 바깥
 * 트랜잭션이 있으면 제약 위반이 이 메서드가 끝난 뒤에 나서 바꿀 수 없다.
 */
@Service
@RequiredArgsConstructor
public class NicknameChangeService {

    private final UserService userService;

    /**
     * 형식은 검사하지 않는다(호출하는 쪽이 {@code NicknameUpdateForm}으로 검사한다).
     *
     * @throws NicknameAlreadyExistsException  다른 사용자가 쓰는 닉네임일 때. 지금 내 닉네임은 해당하지 않는다
     * @throws DataIntegrityViolationException 닉네임이 아닌 제약을 어겼을 때
     */
    public void change(Long userId, String nickname) {
        if (!userService.isNicknameAvailable(nickname, userId)) {
            throw new NicknameAlreadyExistsException();
        }
        try {
            userService.updateNickname(userId, nickname);
        } catch (DataIntegrityViolationException e) {
            if (NewUserSaver.violates(e, NewUserSaver.NICKNAME_UNIQUE_CONSTRAINT)) {
                throw new NicknameAlreadyExistsException(e);
            }
            throw e;
        }
    }
}
