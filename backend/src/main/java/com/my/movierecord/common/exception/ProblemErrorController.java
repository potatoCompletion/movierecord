package com.my.movierecord.common.exception;

import com.my.movierecord.common.api.ApiProblems;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * 서블릿 컨테이너가 오류를 넘기는 경로({@code /error}). MVC 밖에서 난 오류(필터의 예외·{@code sendError}, 예를 들어 모르는
 * 소셜 로그인 제공자로 시작한 OAuth2 요청)가 여기로 온다.
 *
 * <p>Boot 의 기본 {@code BasicErrorController}(이 빈이 있으면 물러난다)를 대신한다. 화면이 없으므로 Whitelabel 오류 페이지를
 * 그리지 않고, 경로와 관계없이 상태별 고정 문구의 {@code Problem} JSON 을 준다. 예외 메시지·스택은 싣지 않는다.
 */
@Controller
public class ProblemErrorController implements ErrorController {

    private final ObjectMapper objectMapper;

    public ProblemErrorController(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @RequestMapping("${server.error.path:${error.path:/error}}")
    public void error(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        Object originalUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        String instance = originalUri instanceof String uri ? uri : request.getRequestURI();
        // 오류 디스패치가 아니라 /error 를 직접 부른 경우: 그런 화면은 없다.
        int code = status instanceof Integer value ? value : HttpServletResponse.SC_NOT_FOUND;
        ApiProblems.writeForStatus(response, objectMapper, code, instance);
    }
}
