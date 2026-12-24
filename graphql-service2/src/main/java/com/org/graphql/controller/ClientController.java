package com.org.graphql.controller;

import com.org.graphql.client.StudentClient;
import com.org.graphql.model.StudentDto;
import com.org.graphql.model.StudentInput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.graphql.client.FieldAccessException;
import org.springframework.graphql.client.GraphQlTransportException;
import org.springframework.graphql.ResponseError;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/students")
public class ClientController {

    private final StudentClient studentClient;

    @GetMapping("/{id}")
    public Mono<StudentDto> getStudent(@PathVariable Long id) {
        return studentClient.getStudent(id);
    }

    @GetMapping("/{id}/filter")
    public Mono<StudentDto> getStudentWithFilter(
            @PathVariable Long id,
            @RequestParam(defaultValue = "All") String subjectType) {
        return studentClient.getStudentWithSubjectFilter(id, subjectType);
    }

    @PostMapping
    public Mono<StudentDto> createStudent(@RequestBody StudentInput input) {
        return studentClient.createStudent(input);
    }

    /**
     * A GraphQL error from graphql-service1 (the field came back null with "errors") surfaces here
     * as {@link FieldAccessException}. Map its classification to the matching HTTP status instead
     * of a blanket 500: NOT_FOUND → 404, BAD_REQUEST → 400, anything else → 502 Bad Gateway.
     * ValidationError means that a value didn't fit the schema. The documents are fixed, so it was the caller's value.
     */
    @ExceptionHandler(FieldAccessException.class)
    public ProblemDetail onGraphQlError(FieldAccessException ex) {
        List<ResponseError> errors = ex.getResponse().getErrors();
        String classification = errors.isEmpty() ? ""
                : String.valueOf(errors.getFirst().getExtensions().get("classification"));
        HttpStatus status = switch (classification) {
            case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "BAD_REQUEST", "ValidationError" -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.BAD_GATEWAY;
        };
        String detail = errors.isEmpty() ? ex.getMessage() : errors.getFirst().getMessage();
        return ProblemDetail.forStatusAndDetail(status, detail);
    }

    /** graphql-service1 is down or too slow. The caller learns that, but not its address; the log has the details. */
    @ExceptionHandler(GraphQlTransportException.class)
    public ProblemDetail onUnreachableServer(GraphQlTransportException ex) {
        log.error("graphql-service1 did not answer", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, "The student service did not answer");
    }
}
