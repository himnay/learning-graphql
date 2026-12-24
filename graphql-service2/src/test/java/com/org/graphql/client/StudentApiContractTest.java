package com.org.graphql.client;

import com.sun.net.httpserver.HttpServer;
import graphql.ErrorType;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The REST API against a stand-in for graphql-service1 that executes every document with
 * graphql-service1's real schema file. If the schema and the documents in StudentClient drift apart, this fails.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudentApiContractTest {

    private static final Path SCHEMA = Path.of("../graphql-service1/src/main/resources/graphql/schema.graphqls");
    private static final JsonMapper JSON = new JsonMapper();
    private static final String ALICE = """
            {"firstName": "Alice", "lastName": "Walker", "email": "alice@example.com", "street": "Baker St", "city": "London",
             "subjects": [{"subjectName": "Java", "marksObtained": 95.0}]}""";

    private static GraphQL graphQl;
    private static int graphQlPort;

    private HttpServer graphQlServer;

    @LocalServerPort
    int port;

    @BeforeAll
    static void readSchema() throws IOException {
        Map<String, Object> student = Map.of("id", "1", "firstName", "John", "lastName", "Smith", "fullName", "John Smith",
                "email", "john@gmail.com", "address", Map.of("street", "Happy Street", "city", "Delhi"),
                "subjects", List.of(Map.of("id", "1", "subjectName", "Java", "marksObtained", 80.0)));
        RuntimeWiring wiring = RuntimeWiring.newRuntimeWiring()
                .type("Query", type -> type.dataFetcher("getStudent", env -> student))
                .type("Mutation", type -> type.dataFetcher("createStudent", env -> student))
                .build();
        graphQl = GraphQL.newGraphQL(new SchemaGenerator()
                .makeExecutableSchema(new SchemaParser().parse(Files.readString(SCHEMA)), wiring)).build();
    }

    @DynamicPropertySource
    static void graphQlServerUrl(DynamicPropertyRegistry registry) throws IOException {
        try (var socket = new java.net.ServerSocket(0)) {
            graphQlPort = socket.getLocalPort();
        }
        registry.add("graphql.server.url", () -> "http://localhost:" + graphQlPort + "/graphql");
    }

    @BeforeEach
    void startGraphQlServer() throws IOException {
        graphQlServer = HttpServer.create(new InetSocketAddress("localhost", graphQlPort), 0);
        graphQlServer.createContext("/graphql", exchange -> {
            Map<?, ?> request = JSON.readValue(exchange.getRequestBody().readAllBytes(), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> variables = (Map<String, Object>) request.get("variables");
            ExecutionResult result = graphQl.execute(ExecutionInput.newExecutionInput()
                    .query((String) request.get("query")).variables(variables == null ? Map.of() : variables));
            // Spring for GraphQL answers a request that fails validation the same way: 400 with a GraphQL body.
            boolean refused = result.getErrors().stream().anyMatch(error -> error.getErrorType() == ErrorType.ValidationError);
            byte[] body = JSON.writeValueAsString(result.toSpecification()).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/graphql-response+json");
            exchange.sendResponseHeaders(refused ? 400 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        graphQlServer.start();
    }

    @AfterEach
    void stopGraphQlServer() {
        graphQlServer.stop(0);
    }

    @Test
    @DisplayName("every REST route sends a document that is valid against graphql-service1's schema")
    void documentsMatchTheSchema() {
        for (ResponseEntity<String> response : List.of(get("/1"), get("/1/filter?subjectType=Java"), post(ALICE))) {
            assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
            assertThat(response.getBody()).contains("\"fullName\":\"John Smith\"", "\"city\":\"Delhi\"", "\"marksObtained\":80.0");
        }
    }

    @Test
    @DisplayName("a subject type that is not in the schema is the caller's mistake: 400")
    void unknownSubjectTypeIs400() {
        ResponseEntity<String> response = get("/1/filter?subjectType=Cobol");

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(400);
    }

    @Test
    @DisplayName("a new student without a required field is the caller's mistake: 400")
    void missingFieldIs400() {
        ResponseEntity<String> response = post("{\"firstName\": \"Alice\"}");

        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(400);
    }

    @Test
    @DisplayName("graphql-service1 being down is 502, and the answer doesn't name its address")
    void unreachableServerIs502() {
        graphQlServer.stop(0);

        ResponseEntity<String> response = get("/1");

        assertThat(response.getStatusCode().value()).isEqualTo(502);
        assertThat(response.getBody()).doesNotContain("localhost", String.valueOf(graphQlPort));
    }

    private ResponseEntity<String> get(String path) {
        return client().get().uri(path).retrieve().toEntity(String.class);
    }

    private ResponseEntity<String> post(String body) {
        return client().post().contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(String.class);
    }

    private RestClient client() {
        return RestClient.builder().baseUrl("http://localhost:" + port + "/api/v1/students")
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }
}
