package com.ssafy.backend.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 계약 비교 규칙 자체를 검증한다. 스프링 컨텍스트 없이 작은 OpenAPI 문서로 돈다. */
class OpenApiContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private static final String BASE = """
            {
              "openapi": "3.1.0",
              "servers": [{"url": "http://localhost:8080"}],
              "paths": {
                "/api/products/{id}": {
                  "get": {
                    "tags": ["상품"],
                    "summary": "상품 상세",
                    "parameters": [{"name": "id", "in": "path", "required": true, "description": "상품 ID",
                                    "schema": {"type": "integer", "format": "int64"}}],
                    "responses": {"200": {"description": "성공", "content": {"*/*": {"schema":
                                  {"$ref": "#/components/schemas/ProductResponse"}}}}}
                  }
                }
              },
              "components": {"schemas": {
                "ProductResponse": {"type": "object", "description": "상품",
                  "properties": {
                    "id": {"type": "integer", "format": "int64"},
                    "title": {"type": "string", "description": "상품명"},
                    "description": {"type": "string"},
                    "category": {"$ref": "#/components/schemas/Category"}
                  }},
                "Category": {"type": "object",
                  "properties": {"name": {"type": "string"},
                                 "children": {"type": "array", "items": {"$ref": "#/components/schemas/Category"}}}}
              }}
            }
            """;

    @Test
    void 같은_문서는_차이가_없다() {
        assertThat(OpenApiContract.diff(read(BASE), read(BASE))).isEmpty();
        assertThat(OpenApiContract.operationCount(read(BASE))).isEqualTo(1);
    }

    @Test
    void 설명_태그_servers만_바뀌면_차이가_아니다() {
        String changed = BASE
                .replace("\"상품 상세\"", "\"상품 상세 조회\"")
                .replace("\"상품명\"", "\"상품 이름\"")
                .replace("[\"상품\"]", "[\"products\"]")
                .replace("http://localhost:8080", "https://example.com");

        assertThat(OpenApiContract.diff(read(BASE), read(changed))).isEmpty();
    }

    @Test
    void 이름이_title인_응답_필드가_사라지면_차이로_잡는다() {
        String removed = BASE.replace("\"title\": {\"type\": \"string\", \"description\": \"상품명\"},", "");

        List<String> diffs = OpenApiContract.diff(read(BASE), read(removed));

        assertThat(diffs).anySatisfy(line -> assertThat(line)
                .contains("GET /api/products/{id}")
                .contains("properties.title 사라짐"));
    }

    @Test
    void 이름이_description인_응답_필드의_타입이_바뀌면_차이로_잡는다() {
        String retyped = BASE.replace("\"description\": {\"type\": \"string\"}", "\"description\": {\"type\": \"integer\"}");

        assertThat(OpenApiContract.diff(read(BASE), read(retyped)))
                .anySatisfy(line -> assertThat(line).contains("properties.description.type"));
    }

    @Test
    void 경로가_사라지거나_필수_파라미터가_바뀌면_차이로_잡는다() {
        String optional = BASE.replace("\"required\": true", "\"required\": false");
        String renamed = BASE.replace("\"/api/products/{id}\"", "\"/api/items/{id}\"");

        assertThat(OpenApiContract.diff(read(BASE), read(optional)))
                .anySatisfy(line -> assertThat(line).contains("params[0].required"));
        assertThat(OpenApiContract.diff(read(BASE), read(renamed)))
                .contains("- 사라짐    GET /api/products/{id}", "+ 새로 생김 GET /api/items/{id}");
    }

    @Test
    void 스키마_이름만_바뀌고_모양이_같으면_차이가_아니다() {
        String renamedSchema = BASE.replace("ProductResponse", "ProductDetailResponse");

        assertThat(OpenApiContract.diff(read(BASE), read(renamedSchema))).isEmpty();
    }

    @Test
    void 스냅샷_형태는_설명을_지우고_이름이_title인_필드는_남긴다() {
        JsonNode snapshot = OpenApiContract.contractOnly(read(BASE));

        JsonNode product = snapshot.at("/components/schemas/ProductResponse");
        assertThat(product.has("description")).isFalse();
        assertThat(product.at("/properties/title/type").asString()).isEqualTo("string");
        assertThat(product.at("/properties/title").has("description")).isFalse();
        assertThat(snapshot.at("/paths/~1api~1products~1{id}/get").has("summary")).isFalse();
        assertThat(snapshot.has("servers")).isFalse();
        assertThat(OpenApiContract.diff(read(BASE), snapshot)).isEmpty();
    }

    private JsonNode read(String json) {
        return mapper.readTree(json);
    }
}
