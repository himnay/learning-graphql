package com.org.graphql.controller;

import com.org.graphql.model.AuthorDto;
import com.org.graphql.model.PostDto;
import com.org.graphql.service.AuthorService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.Map;

@Controller
@RequiredArgsConstructor
public class AuthorGraphQlController {

    private final AuthorService authorService;

    @QueryMapping
    public List<AuthorDto> authors() {
        return authorService.getAllAuthors();
    }

    /** Called once with all the authors of a query, not once per author. */
    @BatchMapping(typeName = "Author", field = "posts")
    public Map<AuthorDto, List<PostDto>> posts(List<AuthorDto> authors) {
        return authorService.getPostsByAuthor(authors);
    }

    @BatchMapping(typeName = "Post", field = "author")
    public Map<PostDto, AuthorDto> author(List<PostDto> posts) {
        return authorService.getAuthorByPost(posts);
    }
}
