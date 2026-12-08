package com.my.movierecord.common.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 생성된 API 인터페이스를 구현한 컨트롤러는 모두 {@link ApiController}를 달아야 한다.
 * 빠뜨리면 {@link ApiExceptionHandler} 범위 밖이 되어 오류 본문이 Problem 형식이 아니게 되므로 빌드에서 막는다.
 */
class ApiControllerConventionTest {

    private static final String GENERATED_API_PACKAGE = "com.my.movierecord.api.generated.api";
    private static final String APP_PACKAGE = "com.my.movierecord";

    @Test
    void 생성_API_인터페이스_구현체는_모두_ApiController다() throws Exception {
        List<Class<?>> apiInterfaces = generatedApiInterfaces();
        assertThat(apiInterfaces).as("생성된 API 인터페이스").isNotEmpty();

        List<Class<?>> implementations = new ArrayList<>();
        for (Class<?> apiInterface : apiInterfaces) {
            ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AssignableTypeFilter(apiInterface));
            for (BeanDefinition candidate : scanner.findCandidateComponents(APP_PACKAGE)) {
                implementations.add(load(candidate));
            }
        }

        assertThat(implementations).as("생성 API 인터페이스 구현체").isNotEmpty();
        assertThat(implementations)
                .allSatisfy(type -> assertThat(AnnotatedElementUtils.hasAnnotation(type, ApiController.class))
                        .as("%s 에 @ApiController 가 없다", type.getName())
                        .isTrue());
    }

    private static List<Class<?>> generatedApiInterfaces() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return definition.getMetadata().isInterface();
            }
        };
        scanner.addIncludeFilter((reader, factory) -> reader.getClassMetadata().isInterface());
        Set<BeanDefinition> candidates = scanner.findCandidateComponents(GENERATED_API_PACKAGE);
        List<Class<?>> result = new ArrayList<>();
        for (BeanDefinition candidate : candidates) {
            result.add(load(candidate));
        }
        return result.stream().distinct().collect(Collectors.toList());
    }

    private static Class<?> load(BeanDefinition definition) throws ClassNotFoundException {
        return ClassUtils.forName(definition.getBeanClassName(), ApiControllerConventionTest.class.getClassLoader());
    }
}
