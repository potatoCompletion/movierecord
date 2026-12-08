package com.my.movierecord.common.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import org.springframework.web.bind.annotation.RestController;

/**
 * spec-first JSON API({@code /api/**}) 컨트롤러 표시. {@link RestController}를 포함한다.
 *
 * <p>생성된 API 인터페이스({@code com.my.movierecord.api.generated.api})를 구현하는 컨트롤러는 반드시 이 애너테이션을
 * 단다. {@link ApiExceptionHandler}가 이 애너테이션으로 범위를 정하므로, 빠뜨리면 오류 본문이 Problem 형식이 아니게 된다.
 * {@code ApiControllerConventionTest}가 누락을 빌드에서 잡는다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
public @interface ApiController {

    @AliasFor(annotation = RestController.class)
    String value() default "";
}
