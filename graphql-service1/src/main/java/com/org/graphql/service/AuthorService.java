package com.org.graphql.service;

import com.org.graphql.model.AuthorDto;
import com.org.graphql.model.PostDto;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Authors and their posts, kept in memory: the example is about batching, not about a database. */
@Service
public class AuthorService {

    private static final List<AuthorDto> AUTHORS = List.of(
            new AuthorDto("1", "Himansu Nayak", "himansu@example.com"),
            new AuthorDto("2", "John Smith", "john@example.com")
    );

    private static final Map<String, List<PostDto>> POSTS_BY_AUTHOR = Map.of(
            "1", List.of(
                    new PostDto("1", "Learning GraphQL", "Deep dive into Spring for GraphQL", "Technology", "1"),
                    new PostDto("2", "Spring Boot 4.1", "What is new in Spring Boot 4.1", "Technology", "1")
            ),
            "2", List.of(
                    new PostDto("3", "Java 25 Features", "Virtual threads, records, pattern matching", "Java", "2")
            )
    );

    public List<AuthorDto> getAllAuthors() {
        return AUTHORS;
    }

    /** One lookup for the whole batch; with a database this would be "WHERE author_id IN (…)". */
    public Map<AuthorDto, List<PostDto>> getPostsByAuthor(List<AuthorDto> authors) {
        return authors.stream()
                .collect(Collectors.toMap(author -> author, author -> POSTS_BY_AUTHOR.getOrDefault(author.id(), List.of())));
    }

    public Map<PostDto, AuthorDto> getAuthorByPost(List<PostDto> posts) {
        Map<String, AuthorDto> authorsById = AUTHORS.stream()
                .collect(Collectors.toMap(AuthorDto::id, author -> author));
        return posts.stream()
                .filter(post -> authorsById.containsKey(post.authorId()))   // left out: the field is null
                .collect(Collectors.toMap(post -> post, post -> authorsById.get(post.authorId())));
    }
}
