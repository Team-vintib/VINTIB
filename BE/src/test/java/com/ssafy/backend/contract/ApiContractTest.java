package com.ssafy.backend.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * FE가 쓰는 API 계약(경로·파라미터·요청/응답 스키마)이 레포 안 스냅샷({@code contract/openapi.json})과 같은지 본다.
 *
 * <p>테스트 컨텍스트의 {@code /v3/api-docs}(springdoc이 컨트롤러·DTO에서 만든 문서)를 받아 비교한다. 무엇을
 * 계약으로 보는지는 {@link OpenApiContract}. 스냅샷에는 계약만 남긴다(설명·예시·태그는 지운다). 그래서 Swagger
 * 설명만 고친 PR은 스냅샷을 건드리지 않는다.
 *
 * <p>계약을 일부러 바꾼 PR이면 스냅샷을 다시 만들고 같은 PR에서 diff를 리뷰한다. FE와 먼저 합의한다(루트
 * {@code CLAUDE.md} "API 계약을 지킨다").
 *
 * <pre>./gradlew test --tests '*.ApiContractTest' -Dcontract.update=true</pre>
 */
@SpringBootTest
class ApiContractTest {

    private static final String SNAPSHOT_RESOURCE = "/contract/openapi.json";

    // Gradle 테스트의 작업 디렉터리는 BE/다.
    private static final Path SNAPSHOT_SOURCE = Path.of("src/test/resources/contract/openapi.json");

    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    private WebApplicationContext context;

    @Test
    void API_계약이_레포_안_스냅샷과_같다() throws Exception {
        JsonNode current = currentSpec();

        if (Boolean.getBoolean("contract.update")) {
            writeSnapshot(current);
            return;
        }

        JsonNode snapshot = snapshot();
        assertThat(OpenApiContract.operationCount(snapshot)).as("스냅샷에 연산이 없다").isPositive();

        List<String> diffs = OpenApiContract.diff(snapshot, current);
        assertThat(diffs)
                .withFailMessage("API 계약이 스냅샷과 %d곳 다르다. 일부러 바꾼 것이면 FE와 합의한 뒤 "
                                + "./gradlew test --tests '*.ApiContractTest' -Dcontract.update=true 로 스냅샷을 다시 만든다.%n%s",
                        diffs.size(), String.join(System.lineSeparator(), diffs))
                .isEmpty();
    }

    private JsonNode currentSpec() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        String body = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        ObjectNode spec = (ObjectNode) mapper.readTree(body);
        // 요청을 받은 호스트 주소라 실행 환경마다 다르다.
        spec.remove("servers");
        return spec;
    }

    private JsonNode snapshot() throws IOException {
        try (InputStream in = getClass().getResourceAsStream(SNAPSHOT_RESOURCE)) {
            assertThat(in).as("스냅샷이 없다: %s (-Dcontract.update=true 로 만든다)", SNAPSHOT_SOURCE).isNotNull();
            return mapper.readTree(in);
        }
    }

    private void writeSnapshot(JsonNode spec) throws IOException {
        Files.createDirectories(SNAPSHOT_SOURCE.getParent());
        String json = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(OpenApiContract.contractOnly(spec));
        Files.writeString(SNAPSHOT_SOURCE, json + "\n", StandardCharsets.UTF_8);
    }
}
