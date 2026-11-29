package com.ssafy.backend.support;

import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 테스트용 PostgreSQL·Redis를 컨테이너로 띄우고 스프링 설정에 연결 정보를 넣는다.
 *
 * <p>{@code src/test/resources/META-INF/spring.factories}로 등록돼, 테스트에서 스프링 컨텍스트가 만들어질 때마다
 * (모든 {@code @SpringBootTest}) 이 초기화기가 먼저 돈다. 컨테이너는 테스트 JVM에서 처음 한 번만 띄우고 모든
 * 컨텍스트가 같이 쓴다. 각 테스트 클래스에 설정을 붙이지 않아도 되고, Docker만 켜져 있으면 된다. Mockito 단위
 * 테스트는 스프링 컨텍스트를 만들지 않으므로 컨테이너를 띄우지 않는다.
 *
 * <p>이미지는 운영 compose와 같은 버전이다. MinIO는 띄우지 않는다. {@code aws.s3.endpoint}를 비워
 * {@code S3BucketInitializer}가 버킷 초기화를 건너뛰게 한다. 오브젝트 스토리지를 쓰는 테스트는 모두 Mockito 단위
 * 테스트다.
 */
public class TestcontainersInitializer
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"))
                    .withDatabaseName("vintib_test");

    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.8-alpine")).withExposedPorts(6379);

    private static synchronized void startOnce() {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
        if (!REDIS.isRunning()) {
            REDIS.start();
        }
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        startOnce();
        // 맨 앞에 넣어 application*.yml과 환경변수보다 먼저 적용되게 한다.
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("testcontainers", Map.of(
                "spring.datasource.url", POSTGRES.getJdbcUrl(),
                "spring.datasource.username", POSTGRES.getUsername(),
                "spring.datasource.password", POSTGRES.getPassword(),
                "spring.data.redis.host", REDIS.getHost(),
                "spring.data.redis.port", String.valueOf(REDIS.getMappedPort(6379)),
                "aws.s3.endpoint", "")));
    }
}
