package com.org.graphql.controller;

import com.org.graphql.config.GraphQlLimitsConfig;
import com.org.graphql.exception.GraphQlExceptionHandler;
import com.org.graphql.exception.StudentNotFoundException;
import com.org.graphql.model.AuthorDto;
import com.org.graphql.model.PostDto;
import com.org.graphql.model.StudentDto;
import com.org.graphql.service.AuthorService;
import com.org.graphql.service.StudentService;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.graphql.autoconfigure.GraphQlAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The real schema, resolvers, limits and error handling, without a web server or a database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = "spring.flyway.enabled=false")
class GraphQlApiTest {

    @Configuration
    @ImportAutoConfiguration({GraphQlAutoConfiguration.class, ValidationAutoConfiguration.class})
    @Import({AuthorService.class, AuthorGraphQlController.class, HelloWorldGraphQlController.class, StudentGraphQlController.class,
            GraphQlExceptionHandler.class, GraphQlLimitsConfig.class})
    static class TestConfig {
    }

    @Autowired
    ExecutionGraphQlService graphQl;

    @MockitoSpyBean
    AuthorService authorService;

    @MockitoBean
    StudentService studentService;

    @Test
    @DisplayName("authors → posts → author costs one service call per level, however many authors there are")
    void nestedListsAreBatched() {
        ExecutionResult result = execute("{ authors { name posts { title author { name } } } }");

        assertThat(result.getErrors()).isEmpty();
        assertThat(result.<Map<String, Object>>getData().toString())
                .contains("name=Himansu Nayak, posts=[{title=Learning GraphQL, author={name=Himansu Nayak}}")
                .contains("title=Java 25 Features, author={name=John Smith}");
        assertThat(mockingDetails(authorService).getInvocations()).hasSize(3);
    }

    @Test
    @DisplayName("a post whose author is unknown has no author, and the other posts of the batch still have theirs")
    void unknownAuthorIsNull() {
        doAnswer(call -> call.<List<AuthorDto>>getArgument(0).stream()
                .collect(Collectors.toMap(author -> author, author -> List.of(
                        new PostDto("9", "Orphan", "", "", "404"), new PostDto("8", "Known", "", "", author.id())))))
                .when(authorService).getPostsByAuthor(any());

        ExecutionResult result = execute("{ authors { posts { title author { name } } } }");

        assertThat(result.getErrors()).isEmpty();
        assertThat(result.<Map<String, Object>>getData().toString())
                .contains("{title=Orphan, author=null}, {title=Known, author={name=John Smith}}");
    }

    @Test
    @DisplayName("a query nested deeper than the limit is refused before any resolver runs")
    void tooDeepQueryIsRefused() {
        String deep = "{ authors " + "{ posts { author ".repeat(10) + "{ name }" + " } }".repeat(10) + " }";

        ExecutionResult result = execute(deep);

        assertThat(onlyError(result).getMessage()).startsWith("maximum query depth exceeded");
        assertThat(mockingDetails(authorService).getInvocations()).isEmpty();
    }

    @Test
    @DisplayName("one request can't ask for the same expensive field hundreds of times through aliases")
    void tooManyFieldsAreRefused() {
        String aliases = IntStream.range(0, 300).mapToObj(i -> "a" + i + ": getStudent(id: 1) { id }")
                .collect(Collectors.joining(" ", "{", "}"));

        ExecutionResult result = execute(aliases);

        assertThat(onlyError(result).getMessage()).startsWith("maximum query complexity exceeded");
        verify(studentService, never()).getStudent(any());
    }

    @Test
    @DisplayName("the fields of a fragment count every time the fragment is used")
    void fragmentsDoNotHideFields() {
        String subjects = IntStream.range(0, 20).mapToObj(i -> "s" + i + ": subjects { id }").collect(Collectors.joining(" "));
        String students = IntStream.range(0, 20).mapToObj(i -> "a" + i + ": getStudent(id: 1) { ...S }")
                .collect(Collectors.joining(" "));

        ExecutionResult result = execute("{ " + students + " } fragment S on StudentDto { " + subjects + " }");

        // 20 students with 20 × 2 fields each
        assertThat(onlyError(result).getMessage()).isEqualTo("maximum query complexity exceeded 820 > 300");
        verify(studentService, never()).getStudent(any());
    }

    @Test
    @DisplayName("a chain of fragments is measured where it is deepest, and quickly although it doubles at every step")
    void nestedFragmentsAreMeasured() {
        String chain = IntStream.range(0, 200).mapToObj(i -> "fragment F%d on Author { a: posts { author { ...F%d } } b: posts { author { ...F%d } } }"
                .formatted(i, i + 1, i + 1)).collect(Collectors.joining(" ")) + " fragment F200 on Author { name }";

        assertThat(onlyError(execute("{ x: authors { ...F199 } authors { ...F0 } } " + chain)).getMessage())
                .isEqualTo("maximum query depth exceeded 402 > 20");
        assertThat(onlyError(execute("{ authors { ...F192 } } " + chain.substring(chain.indexOf("fragment F192 ")))).getMessage())
                .startsWith("maximum query complexity exceeded");
        assertThat(mockingDetails(authorService).getInvocations()).isEmpty();
    }

    @Test
    @DisplayName("the limits leave room for the introspection query that GraphiQL sends")
    void introspectionStaysWithinTheLimits() {
        // What graphql-js 16, the library behind GraphiQL, sends: 15 levels deep and 230 fields.
        String type = "kind name ofType { ".repeat(9) + "kind name" + " }".repeat(9);
        String argument = "name description type { " + type + " } defaultValue isDeprecated deprecationReason";
        String introspection = """
                { __schema {
                    description queryType { name kind } mutationType { name kind } subscriptionType { name kind }
                    types {
                        kind name description specifiedByURL isOneOf
                        fields(includeDeprecated: true) {
                            name description args(includeDeprecated: true) { %2$s } type { %1$s } isDeprecated deprecationReason
                        }
                        inputFields(includeDeprecated: true) { %2$s }
                        interfaces { %1$s }
                        enumValues(includeDeprecated: true) { name description isDeprecated deprecationReason }
                        possibleTypes { %1$s }
                    }
                    directives { name description isRepeatable locations args(includeDeprecated: true) { %2$s } }
                } }""".formatted(type, argument);

        assertThat(execute(introspection).getErrors()).isEmpty();
    }

    @Test
    @DisplayName("an id that is not a number is the caller's mistake: BAD_REQUEST, not INTERNAL_ERROR")
    void malformedIdIsBadRequest() {
        GraphQLError error = onlyError(execute("{ getStudent(id: \"abc\") { id } }"));

        assertThat(error.getErrorType()).hasToString("BAD_REQUEST");
        assertThat(error.getMessage()).contains("id").doesNotContain("java", "Exception");
    }

    @Test
    @DisplayName("an unknown student is NOT_FOUND, and an unexpected failure says nothing about its cause")
    void errorsDoNotLeakDetails() {
        when(studentService.getStudent(9999L)).thenThrow(new StudentNotFoundException(9999L));
        when(studentService.getStudent(1L)).thenThrow(new IllegalStateException("password=secret at db-host:5432"));

        GraphQLError notFound = onlyError(execute("{ getStudent(id: 9999) { id } }"));
        assertThat(notFound.getErrorType()).hasToString("NOT_FOUND");
        assertThat(notFound.getMessage()).isEqualTo("Student not found with id: 9999");

        GraphQLError unexpected = onlyError(execute("{ getStudent(id: 1) { id } }"));
        assertThat(unexpected.getErrorType()).hasToString("INTERNAL_ERROR");
        assertThat(unexpected.getMessage()).isEqualTo("Internal server error");
    }

    @Test
    @DisplayName("text longer than its database column is refused as BAD_REQUEST")
    void tooLongTextIsBadRequest() {
        GraphQLError error = onlyError(execute("""
                mutation { createStudent(student: {
                    firstName: "%s", lastName: "Walker", email: "alice@example.com", street: "Baker St", city: "London",
                    subjects: [{ subjectName: "Java", marksObtained: 95 }]
                }) { id } }""".formatted("a".repeat(51))));

        assertThat(error.getErrorType()).hasToString("BAD_REQUEST");
        assertThat(error.getMessage()).contains("student.firstName");
        verify(studentService, never()).createStudent(any());
    }

    @Test
    @DisplayName("a student without a last name has a full name without the word null")
    void fullNameWithoutLastName() {
        when(studentService.getStudent(1L)).thenReturn(new StudentDto(1L, "Prince", null, null));

        ExecutionResult result = execute("{ getStudent(id: 1) { fullName } }");

        assertThat(result.<Map<String, Object>>getData()).hasToString("{getStudent={fullName=Prince}}");
    }

    @Test
    @DisplayName("fullNameRequestObject accepts a missing request, as the schema promises")
    void optionalRequestObjectMayBeMissing() {
        ExecutionResult result = execute("{ fullNameRequestObject }");

        assertThat(result.getErrors()).isEmpty();
    }

    private ExecutionResult execute(String document) {
        return graphQl.execute(new DefaultExecutionGraphQlRequest(document, null, Map.of(), Map.of(), "test", Locale.ENGLISH))
                .block().getExecutionResult();
    }

    private static GraphQLError onlyError(ExecutionResult result) {
        assertThat(result.getErrors()).hasSize(1);
        return result.getErrors().getFirst();
    }
}
