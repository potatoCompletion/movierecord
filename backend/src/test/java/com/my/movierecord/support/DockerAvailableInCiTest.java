package com.my.movierecord.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.testcontainers.DockerClientFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CI 에서는 Docker 가 있어야 한다. Testcontainers 테스트는 Docker 가 없으면 조용히 건너뛰므로({@code disabledWithoutDocker}),
 * CI 에서 그렇게 되면 여기서 실패시킨다. 로컬(CI 환경 변수 없음)에서는 돌지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "CI", matches = "true")
class DockerAvailableInCiTest {

    @Test
    void CI_에서는_Docker_를_쓸_수_있다() {
        assertThat(DockerClientFactory.instance().isDockerAvailable()).isTrue();
    }
}
