package com.org.graphql.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** The sizes are those of the database columns, so a value that doesn't fit is refused here. */
public record StudentInput(
        @NotBlank @Size(max = 50) String firstName,
        @NotBlank @Size(max = 50) String lastName,
        @Email @NotBlank @Size(max = 100) String email,
        @NotBlank @Size(max = 100) String street,
        @NotBlank @Size(max = 45) String city,
        @NotEmpty List<@Valid SubjectInput> subjects
) {
}
