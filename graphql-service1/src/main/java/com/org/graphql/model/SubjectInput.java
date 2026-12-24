package com.org.graphql.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record SubjectInput(
        @NotBlank @Size(max = 45) String subjectName,
        @PositiveOrZero Double marksObtained
) {
}
