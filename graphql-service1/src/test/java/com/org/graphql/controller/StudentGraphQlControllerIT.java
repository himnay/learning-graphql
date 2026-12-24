package com.org.graphql.controller;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudentGraphQlControllerIT {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine")
            .withDatabaseName("graphql_db")
            .withUsername("graphql")
            .withPassword("graphql");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> true);
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    RestClient restClient;

    @BeforeEach
    void setUp() {
        restClient = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> graphql(String query) {
        return restClient.post()
                .uri("/graphql")
                .body(Map.of("query", query))
                .retrieve()
                .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> graphqlWithVariables(String query, Map<String, Object> variables) {
        return restClient.post()
                .uri("/graphql")
                .body(Map.of("query", query, "variables", variables))
                .retrieve()
                .body(Map.class);
    }

    @Test
    @DisplayName("getStudent returns basic fields (first name and last name) for an existing student")
    void getStudent_returnsBasicFields() {
        var result = graphql("{ getStudent(id: \"1\") { id firstName lastName email } }");
        @SuppressWarnings("unchecked")
        var student = (Map<String, Object>) ((Map<String, Object>) result.get("data")).get("getStudent");
        assertThat(student.get("firstName")).isEqualTo("John");
        assertThat(student.get("lastName")).isEqualTo("Smith");
    }

    @Test
    @DisplayName("getStudent resolves fullName via the field resolver by combining first and last name")
    void getStudent_returnsFullNameViaFieldResolver() {
        var result = graphql("{ getStudent(id: \"1\") { fullName } }");
        @SuppressWarnings("unchecked")
        var student = (Map<String, Object>) ((Map<String, Object>) result.get("data")).get("getStudent");
        assertThat(student.get("fullName")).isEqualTo("John Smith");
    }

    @Test
    @DisplayName("getStudent resolves the nested address via the field resolver")
    void getStudent_returnsAddressViaFieldResolver() {
        var result = graphql("{ getStudent(id: \"1\") { address { street city } } }");
        @SuppressWarnings("unchecked")
        var student = (Map<String, Object>) ((Map<String, Object>) result.get("data")).get("getStudent");
        @SuppressWarnings("unchecked")
        var address = (Map<String, Object>) student.get("address");
        assertThat(address.get("city")).isEqualTo("Delhi");
    }

    @Test
    @DisplayName("getStudent filters subjects to only those matching the Java subject type")
    void getStudent_returnsSubjectsFilteredByJava() {
        var result = graphql("{ getStudent(id: \"1\") { subjects(subjectType: Java) { subjectName } } }");
        @SuppressWarnings("unchecked")
        var student = (Map<String, Object>) ((Map<String, Object>) result.get("data")).get("getStudent");
        @SuppressWarnings("unchecked")
        var subjects = (List<Map<String, Object>>) student.get("subjects");
        assertThat(subjects).hasSize(1);
        assertThat(subjects.getFirst().get("subjectName")).isEqualTo("Java");
    }

    @Test
    @DisplayName("createStudent mutation persists a new student and returns the generated id")
    void createStudent_persistsAndReturns() {
        String mutation = """
                mutation CreateStudent($student: StudentInput!) {
                    createStudent(student: $student) { id firstName lastName email }
                }
                """;
        var variables = Map.<String, Object>of("student", Map.of(
                "firstName", "Alice",
                "lastName", "Walker",
                "email", "alice@test.com",
                "street", "Baker St",
                "city", "London",
                "subjects", List.of(Map.of("subjectName", "Java", "marksObtained", 95.0))
        ));
        var result = graphqlWithVariables(mutation, variables);
        @SuppressWarnings("unchecked")
        var student = (Map<String, Object>) ((Map<String, Object>) result.get("data")).get("createStudent");
        assertThat(student.get("firstName")).isEqualTo("Alice");
        var stored = graphql("{ getStudent(id: %s) { fullName address { street city } subjects { subjectName marksObtained } } }"
                .formatted(student.get("id")));
        assertThat(stored.get("data")).hasToString("{getStudent={fullName=Alice Walker, address={street=Baker St, city=London}, "
                + "subjects=[{subjectName=Java, marksObtained=95.0}]}}");
    }

    @Test
    @DisplayName("createStudent rejects input that breaks the StudentInput constraints with BAD_REQUEST")
    void createStudent_invalidInput_returnsBadRequest() {
        String mutation = """
                mutation CreateStudent($student: StudentInput!) {
                    createStudent(student: $student) { id }
                }
                """;
        var variables = Map.<String, Object>of("student", Map.of(
                "firstName", " ",
                "lastName", "Walker",
                "email", "not-an-email",
                "street", "Baker St",
                "city", "London",
                "subjects", List.of(Map.of("subjectName", "Java", "marksObtained", -1.0))
        ));
        var result = graphqlWithVariables(mutation, variables);

        @SuppressWarnings("unchecked")
        var errors = (List<Map<String, Object>>) result.get("errors");
        assertThat(errors).hasSize(1);
        @SuppressWarnings("unchecked")
        var extensions = (Map<String, Object>) errors.getFirst().get("extensions");
        assertThat(extensions.get("classification")).isEqualTo("BAD_REQUEST");
        assertThat((String) errors.getFirst().get("message"))
                .contains("student.email", "student.firstName", "marksObtained");
        assertThat(((Map<?, ?>) result.get("data")).get("createStudent")).isNull();
    }

    @Test
    @DisplayName("getStudent returns a GraphQL error when the student id does not exist")
    void getStudent_notFound_returnsError() {
        var result = graphql("{ getStudent(id: \"9999\") { firstName } }");
        assertThat(result.get("errors").toString()).contains("Student not found with id: 9999", "NOT_FOUND");
    }

    @Test
    @DisplayName("fields the client leaves out cost nothing: the name alone loads the student row and no other")
    void getStudent_loadsOnlyWhatWasAskedFor() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        graphql("{ getStudent(id: 1) { firstName } }");
        assertThat(statistics.getEntityLoadCount()).isEqualTo(1);

        statistics.clear();
        graphql("{ getStudent(id: 1) { firstName address { city } subjects { subjectName } } }");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(3);
        assertThat(statistics.getEntityLoadCount()).isEqualTo(4);   // student, address, two subjects
    }

    @Test
    @DisplayName("a student with an empty address, last name and subject name, as the database allows, is still readable")
    void getStudent_withMissingOptionalData() {
        Long id = jdbc.queryForObject("INSERT INTO student (first_name) VALUES ('Prince') RETURNING id", Long.class);
        jdbc.update("INSERT INTO subject (marks_obtained, student_id) VALUES (50, ?)", id);

        var result = graphql("{ getStudent(id: %d) { fullName address { city } subjects(subjectType: Java) { subjectName } } }".formatted(id));

        assertThat(result).doesNotContainKey("errors");
        assertThat(result.get("data")).hasToString("{getStudent={fullName=Prince, address=null, subjects=[]}}");
    }

    @Test
    @DisplayName("helloWorld query returns the expected greeting message")
    void helloWorld_returnsGreeting() {
        var result = graphql("{ helloWorld }");
        @SuppressWarnings("unchecked")
        var data = (Map<String, Object>) result.get("data");
        assertThat(data.get("helloWorld")).isEqualTo("Hello, GraphQL World!");
    }

    @Test
    @DisplayName("authors query returns every author with their own posts")
    void authors_returnsAuthorList() {
        var result = graphql("{ authors { name posts { title } } }");
        @SuppressWarnings("unchecked")
        var data = (Map<String, Object>) result.get("data");
        @SuppressWarnings("unchecked")
        var authors = (List<?>) data.get("authors");
        assertThat(authors).hasSize(2);
        assertThat(authors.getLast()).hasToString("{name=John Smith, posts=[{title=Java 25 Features}]}");
    }
}
